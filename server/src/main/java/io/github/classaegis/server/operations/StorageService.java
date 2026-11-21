package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.audit.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.core.env.Environment;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import tools.jackson.databind.JsonNode;
import javax.sql.DataSource;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.util.*;

@Service
public class StorageService {
    private final OpsSupport o; private final AuditService audit; private final DataSource source; private final TransactionTemplate tx; private final Environment env;
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(StorageService.class);
    public StorageService(OpsSupport o,AuditService audit,DataSource source,TransactionTemplate tx,Environment env) { this.o=o;this.audit=audit;this.source=source;this.tx=tx;this.env=env; }
    private Path directory() throws Exception {
        Path dir=Path.of(env.getProperty("sp.storage.backup-directory","./data/backups")).toAbsolutePath().normalize();
        Files.createDirectories(dir); if(Files.isSymbolicLink(dir)) throw new IllegalStateException("backup directory cannot be a symlink");
        if(Files.getFileStore(dir).supportsFileAttributeView("posix")) Files.setPosixFilePermissions(dir,PosixFilePermissions.fromString("rwx------")); return dir.toRealPath();
    }
    private Path file(String id,String suffix) throws Exception { UUID.fromString(id); Path dir=directory(); Path p=dir.resolve(id+suffix);if(Files.isSymbolicLink(p))throw new IllegalStateException("backup file cannot be a symlink");return p; }
    private byte[] key() throws Exception { String path=env.getProperty("sp.storage.backup-key-file","");if(path.isBlank()) throw new IllegalStateException("backup key not configured");return BackupArchive.key(Path.of(path)); }
    private boolean configured() { try { key(); return true; } catch(Exception e) { return false; } }
    public Object status() {
        Map<String,Object> result=new LinkedHashMap<>(); result.put("keyConfigured",configured()); result.put("policy",policy());
        try {var dir=directory();var store=Files.getFileStore(dir);result.put("available",true);result.put("freeBytes",store.getUsableSpace());result.put("totalBytes",store.getTotalSpace());}
        catch(Exception e){result.put("available",false);result.put("errorCode","E_STORAGE_UNAVAILABLE");}
        result.put("backups",o.db.list("SELECT state,COUNT(*) AS count,COALESCE(SUM(size_bytes),0) AS bytes FROM local_backup WHERE school_id=? GROUP BY state",o.school.id()));
        result.put("cloudQueue",o.db.one("SELECT COUNT(*) AS pending,MIN(created_at) AS oldest_at FROM cloud_outbox WHERE state='READY'"));
        result.put("scope","数据库一致性加密快照；不包含密钥文件、媒体文件和安装包");return result;
    }
    public Object policy() {
        var row=o.db.one("SELECT * FROM storage_policy WHERE school_id=?",o.school.id());
        return row==null?Map.of("revision",0,"backup_enabled",false,"retention_days",30,"interval_hours",24):row;
    }
    @Transactional public Object savePolicy(JsonNode b,String actor) {
        o.lockSchool(); var old=o.db.one("SELECT * FROM storage_policy WHERE school_id=? FOR UPDATE",o.school.id());long revision=old==null?0:Db.num(old,"revision");
        if(!b.path("revision").isIntegralNumber() || b.path("revision").longValue()!=revision) throw new ApiException(409,"E_REVISION_CONFLICT","备份策略已修改");
        boolean enabled=OpsSupport.bool(b,"enabled");int retention=OpsSupport.integer(b,"retentionDays",1,3650),interval=OpsSupport.integer(b,"intervalHours",1,168);
        if(enabled && !configured()) throw new ApiException(409,"E_BACKUP_KEY_MISSING","请先配置独立备份密钥文件");
        Long next=enabled?Db.now()+interval*3600000L:null;
        if(old==null)o.db.update("INSERT INTO storage_policy(school_id,backup_enabled,retention_days,interval_hours,next_backup_at) VALUES(?,?,?,?,?)",o.school.id(),enabled,retention,interval,next);
        else o.db.update("UPDATE storage_policy SET backup_enabled=?,retention_days=?,interval_hours=?,next_backup_at=?,revision=revision+1 WHERE school_id=?",enabled,retention,interval,next,o.school.id());
        audit.record(actor,"BACKUP_POLICY_SAVE",o.school.id(),"SUCCESS");return policy();
    }
    public Object list(int offset,int limit) {OpsSupport.page(offset,limit);return o.db.list("SELECT * FROM local_backup WHERE school_id=? ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",o.school.id(),limit,offset);}
    @Transactional public Object enqueue(String requestId,String actor) {
        o.lockSchool(); String req=OpsSupport.requestId(requestId);var old=o.db.one("SELECT * FROM local_backup WHERE school_id=? AND request_id=?",o.school.id(),req);if(old!=null)return old;
        if(!configured())throw new ApiException(409,"E_BACKUP_KEY_MISSING","请先配置独立备份密钥文件");
        if(o.db.count("SELECT COUNT(*) FROM local_backup WHERE state IN ('QUEUED','RUNNING')")>=1)throw new ApiException(409,"E_BACKUP_BUSY","已有备份正在排队或执行");
        String id=Db.id();o.db.update("INSERT INTO local_backup(id,school_id,request_id,state,created_by,created_at) VALUES(?,?,?,'QUEUED',?,?)",id,o.school.id(),req,actor,Db.now());audit.record(actor,"BACKUP_ENQUEUE",id,"SUCCESS");return o.row("local_backup",id,false);
    }
    @EventListener(ApplicationReadyEvent.class) public void interrupted() {
        var rows=o.db.list("SELECT id FROM local_backup WHERE state='RUNNING'");
        o.db.update("UPDATE local_backup SET state='FAILED',finished_at=?,error_code='E_BACKUP_INTERRUPTED' WHERE state='RUNNING'",Db.now());
        for(var row:rows)try{String id=Db.str(row,"id");Files.deleteIfExists(file(id,".part"));Files.deleteIfExists(file(id,".caeb"));}catch(Exception e){log.warn("Interrupted backup cleanup failed");}
    }
    public void work() {
        String id=tx.execute(s->{var row=o.db.one("SELECT * FROM local_backup WHERE school_id=? AND state='QUEUED' ORDER BY created_at,id LIMIT 1 FOR UPDATE SKIP LOCKED",o.school.id());if(row==null)return null;String value=Db.str(row,"id");o.db.update("UPDATE local_backup SET state='RUNNING' WHERE id=?",value);return value;});
        if(id==null)return;
        try {
            Path part=file(id,".part"),destination=file(id,".caeb");Files.deleteIfExists(part);byte[] key=key();
            long usable=Files.getFileStore(part.getParent()).getUsableSpace();
            if(usable<256*1024*1024L)throw new IllegalStateException("backup disk space insufficient");
            long maxBytes=Math.min(env.getProperty("sp.storage.max-backup-bytes",Long.class,1073741824L),usable-128*1024*1024L);
            long rows;
            try(Connection c=source.getConnection()) {
                c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);c.setReadOnly(true);c.setAutoCommit(false);
                try {rows=BackupArchive.write(c,part,key,o.json,o.school.code(),maxBytes);c.commit();}catch(Exception e){c.rollback();throw e;}
            }
            Files.move(part,destination,StandardCopyOption.ATOMIC_MOVE);
            var verified=BackupArchive.read(destination,key,o.json,(table,columns,values)->{});
            if(verified.rows()!=rows)throw new IllegalStateException("backup row mismatch");
            String hash=BackupArchive.sha256(destination);long size=Files.size(destination);
            tx.executeWithoutResult(s->{o.db.update("UPDATE local_backup SET state='COMPLETED',size_bytes=?,sha256=?,row_count=?,finished_at=?,verified_at=?,error_code=NULL WHERE id=?",size,hash,verified.rows(),Db.now(),Db.now(),id);audit.record("backup-worker","BACKUP_COMPLETE",id,"SUCCESS");});
        } catch(Exception e) {
            log.warn("Backup {} failed: {}",id,e.getClass().getSimpleName());
            o.db.update("UPDATE local_backup SET state='FAILED',finished_at=?,error_code='E_BACKUP_FAILED' WHERE id=?",Db.now(),id);
            try{Files.deleteIfExists(file(id,".part"));Files.deleteIfExists(file(id,".caeb"));}catch(Exception ignored){}
        }
    }
    public synchronized Object verify(String id,String actor) {
        var row=o.row("local_backup",id,false);if(!Db.str(row,"state").equals("COMPLETED"))throw new ApiException(409,"E_BACKUP_NOT_READY","备份尚未完成");
        try {
            Path file=file(id,".caeb");if(!BackupArchive.sha256(file).equals(Db.str(row,"sha256")))throw new IllegalStateException("hash mismatch");
            var result=BackupArchive.read(file,key(),o.json,(table,columns,values)->{});
            if(!result.schoolCode().equals(o.school.code()) || result.rows()!=Db.num(row,"row_count"))throw new IllegalStateException("manifest mismatch");
            try(var c=source.getConnection()){if(!result.migrations().equals(o.json.mapper.valueToTree(BackupArchive.migrations(c))))throw new IllegalStateException("schema mismatch");}
            tx.executeWithoutResult(s->{o.db.update("UPDATE local_backup SET verified_at=?,error_code=NULL WHERE id=?",Db.now(),id);audit.record(actor,"BACKUP_VERIFY",id,"SUCCESS");});
            return Map.of("verified",true,"rows",result.rows(),"tables",BackupArchive.TABLES.size(),"restoreMode","OFFLINE_EMPTY_DATABASE_ONLY");
        } catch(Exception e) {o.db.update("UPDATE local_backup SET error_code='E_BACKUP_VERIFY_FAILED' WHERE id=?",id);throw new ApiException(409,"E_BACKUP_VERIFY_FAILED","完整性、密钥或数据库版本校验失败");}
    }
    public void scheduled() {
        tx.executeWithoutResult(s->{
            o.lockSchool();var p=o.db.one("SELECT * FROM storage_policy WHERE school_id=? FOR UPDATE",o.school.id());
            if(p==null || !Boolean.TRUE.equals(p.get("backup_enabled")) || p.get("next_backup_at")==null || Db.num(p,"next_backup_at")>Db.now())return;
            if(!configured() || o.db.count("SELECT COUNT(*) FROM local_backup WHERE state IN ('QUEUED','RUNNING')")>0)return;
            enqueue(Db.id(),"backup-scheduler");o.db.update("UPDATE storage_policy SET next_backup_at=? WHERE school_id=?",Db.now()+Db.num(p,"interval_hours")*3600000,o.school.id());
        });
    }
    public synchronized void retain() {
        var p=o.db.one("SELECT * FROM storage_policy WHERE school_id=?",o.school.id());if(p==null)return;
        // 只清理本模块生成的旧归档，至少保留一份已校验的新备份；不清业务或审计数据。
        var keep=o.db.one("SELECT id FROM local_backup WHERE school_id=? AND state='COMPLETED' AND verified_at IS NOT NULL AND error_code IS NULL ORDER BY created_at DESC,id DESC LIMIT 1",o.school.id());if(keep==null)return;
        for(var row:o.db.list("SELECT id FROM local_backup WHERE school_id=? AND state='COMPLETED' AND error_code IS NULL AND id<>? AND created_at<? LIMIT 20",o.school.id(),Db.str(keep,"id"),Db.now()-Db.num(p,"retention_days")*86400000L)) {
            String id=Db.str(row,"id");try{Files.deleteIfExists(file(id,".caeb"));o.db.update("UPDATE local_backup SET state='EXPIRED' WHERE id=?",id);}catch(Exception e){log.warn("Backup retention {} failed",id);}
        }
    }
}
