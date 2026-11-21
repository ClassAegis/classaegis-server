package io.github.classaegis.server.operations;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.common.*;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ContentDisposition;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Service
public class ResourceCache {
    private static final int CHUNK=64*1024;
    private final OpsSupport ops;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final CommandService commands;
    private final Semaphore uploadSlot=new Semaphore(1);
    private final Map<String,Integer> downloads=new HashMap<>();

    public ResourceCache(OpsSupport ops,AuditService audit,TransactionTemplate tx,CommandService commands) {
        this.ops=ops;
        this.audit=audit;
        this.tx=tx;
        this.commands=commands;
    }

    private Map<String,Object> settings() {
        var row=ops.db.one("SELECT * FROM resource_cache_settings WHERE school_id=?",ops.school.id());
        return row==null?Map.of("revision",0,"quota_mb",512,"max_mbps",100,"concurrency",4,"resume",true,
            "start_time","00:00","end_time","00:00"):row;
    }
    private long usage() {
        return ops.db.count("SELECT COALESCE(SUM(byte_size),0) FROM resource_cache_file WHERE school_id=?",ops.school.id());
    }
    public Object list(int offset,int limit) {
        OpsSupport.page(offset,limit);
        String school=ops.school.id();
        var items=ops.db.list("SELECT * FROM resource_cache_file WHERE school_id=? ORDER BY created_at DESC,hash LIMIT ? OFFSET ?",school,limit,offset);
        items.forEach(file->file.put("names",ops.json.read(Db.str(file,"names"))));
        return Map.of("settings",settings(),"items",items,"usedBytes",usage(),
            "total",ops.db.count("SELECT COUNT(*) FROM resource_cache_file WHERE school_id=?",school));
    }
    public synchronized Object save(JsonNode body,String actor) {
        return tx.execute(status->{
            writeRole(actor);
            ops.lockSchool();
            var old=settings();
            OpsSupport.revision(old,body);
            int quota=OpsSupport.integer(body,"quotaMB",16,65536);
            int bw=OpsSupport.integer(body,"maxMbps",1,10000);
            int concurrency=OpsSupport.integer(body,"concurrency",1,32);
            boolean resume=OpsSupport.bool(body,"resume");
            String start=clock(body,"start"),end=clock(body,"end");
            if(quota*1048576L<usage()) throw ApiException.invalid("配额须覆盖已有文件");
            if(!downloads.isEmpty()) throw new ApiException(409,"E_CACHE_BUSY","请等待当前下载结束后保存设置");
            String school=ops.school.id();
            if(Db.num(old,"revision")==0) ops.db.update("""
                INSERT INTO resource_cache_settings(school_id,quota_mb,max_mbps,concurrency,resume,start_time,end_time)
                VALUES(?,?,?,?,?,?,?)
                """,school,quota,bw,concurrency,resume,start,end);
            else ops.db.update("""
                UPDATE resource_cache_settings SET quota_mb=?,max_mbps=?,concurrency=?,resume=?,start_time=?,end_time=?,revision=revision+1
                WHERE school_id=?
                """,quota,bw,concurrency,resume,start,end,school);
            audit.record(actor,"RESOURCE_CACHE_SETTINGS",school,"SUCCESS");
            return settings();
        });
    }
    public Object upload(String name,InputStream input,String actor) throws IOException {
        writeRole(actor);
        name=name.strip();
        if(name.isEmpty() || name.length()>160 || name.chars().anyMatch(Character::isISOControl)
            || name.contains("/") || name.contains("\\")) throw ApiException.invalid("文件名无效");
        if(!uploadSlot.tryAcquire()) throw new ApiException(429,"E_CACHE_BUSY","当前有文件正在上传");
        try {
            byte[] contents=input.readNBytes(RequestIdentity.RESOURCE_UPLOAD_MAX+1);
            if(contents.length==0 || contents.length>RequestIdentity.RESOURCE_UPLOAD_MAX)
                throw new ApiException(413,"E_PAYLOAD_TOO_LARGE","文件须为 1 字节至 32 MiB");
            String filename=name;
            return tx.execute(status->store(filename,contents,actor));
        } finally {
            uploadSlot.release();
        }
    }
    private Object store(String name,byte[] bytes,String actor) {
        writeRole(actor);
        ops.lockSchool();
        String hash;
        try { hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        String school=ops.school.id();
        var previous=ops.db.one("SELECT names FROM resource_cache_file WHERE school_id=? AND hash=?",school,hash);
        if(previous!=null) {
            var names=new LinkedHashSet<String>();
            ops.json.read(Db.str(previous,"names")).forEach(node->names.add(node.asText()));
            if(names.size()<32) names.add(name);
            ops.db.update("UPDATE resource_cache_file SET names=?,hits=hits+1 WHERE school_id=? AND hash=?",ops.json.write(names),school,hash);
        } else {
            if(usage()+bytes.length>Db.num(settings(),"quota_mb")*1048576L)
                throw new ApiException(409,"E_CACHE_QUOTA","缓存配额不足");
            ops.db.update("INSERT INTO resource_cache_file(school_id,hash,byte_size,names,created_at) VALUES(?,?,?,?,?)",
                school,hash,bytes.length,ops.json.write(List.of(name)),Db.now());
            for(int at=0;at<bytes.length;at+=CHUNK) {
                byte[] part=Arrays.copyOfRange(bytes,at,Math.min(at+CHUNK,bytes.length));
                ops.db.update("INSERT INTO resource_cache_chunk(school_id,hash,chunk_index,content) VALUES(?,?,?,?)",
                    school,hash,at/CHUNK,Base64.getEncoder().encodeToString(part));
            }
        }
        audit.record(actor,"RESOURCE_CACHE_UPLOAD",hash,"SUCCESS");
        return Map.of("hash",hash,"deduplicated",previous!=null);
    }
    public synchronized void delete(String hash,String actor) {
        writeRole(actor);
        if(downloads.containsKey(hash)) throw new ApiException(409,"E_CACHE_BUSY","该文件正在下载");
        tx.executeWithoutResult(status->{
            ops.lockSchool();
            if(ops.db.update("DELETE FROM resource_cache_file WHERE school_id=? AND hash=?",ops.school.id(),hash)==0) throw missing();
            audit.record(actor,"RESOURCE_CACHE_DELETE",hash,"SUCCESS");
        });
    }
    @org.springframework.transaction.annotation.Transactional
    public Object distribute(String hash,JsonNode body,String actor) {
        writeRole(actor);
        ops.lockSchool();
        var policy=settings();
        if(!withinWindow(Db.str(policy,"start_time"),Db.str(policy,"end_time")))
            throw new ApiException(409,"E_CACHE_WINDOW","当前不在下载时段内");
        var targets=ops.deviceSnapshot(body.path("deviceIds")).stream().map(row->Db.str(row,"id")).toList();
        var file=ops.db.one("SELECT byte_size FROM resource_cache_file WHERE school_id=? AND hash=? FOR UPDATE",ops.school.id(),hash);
        if(file==null) throw missing();
        var payload=ops.json.mapper.valueToTree(Map.of("sha256",hash,"size",Db.num(file,"byte_size")));
        var task=commands.distributeResource(targets,payload,Db.now()+86_400_000L,actor);
        audit.record(actor,"RESOURCE_CACHE_DISTRIBUTE",task.get("taskId").toString(),"SUCCESS");
        return task;
    }
    public void downloadForDevice(String device,String hash,String messageId,String range,String ifRange,HttpServletResponse response) throws IOException {
        if(!hash.matches("[a-f0-9]{64}")) throw missing();
        if(ops.db.count("""
            SELECT COUNT(*) FROM command_target c JOIN command_task t ON t.id=c.task_id
            WHERE c.msg_id=? AND c.device_id=? AND t.school_id=? AND c.dispatch_allowed=TRUE
              AND c.status IN ('PENDING','DELIVERED','EXECUTING') AND t.type='CACHE_RESOURCE'
              AND JSON_UNQUOTE(JSON_EXTRACT(t.payload,'$.sha256'))=?
              AND COALESCE(c.executing_at+t.execution_timeout_ms,t.expires_at)>?
            """,messageId,device,ops.school.id(),hash,Db.now())!=1) throw missing();
        download(hash,range,ifRange,response);
    }
    public void download(String hash,String range,String ifRange,HttpServletResponse response) throws IOException {
        Map<String,Object> file,policy;
        synchronized(this) {
            policy=settings();
            file=ops.db.one("SELECT * FROM resource_cache_file WHERE school_id=? AND hash=?",ops.school.id(),hash);
            if(file==null) throw missing();
            if(!withinWindow(Db.str(policy,"start_time"),Db.str(policy,"end_time")))
                throw new ApiException(409,"E_CACHE_WINDOW","当前不在下载时段内");
            if(downloads.values().stream().mapToInt(Integer::intValue).sum()>=Db.num(policy,"concurrency"))
                throw new ApiException(429,"E_CACHE_BUSY","已达到并发下载上限");
            downloads.merge(hash,1,Integer::sum);
        }
        try {
            int size=(int)Db.num(file,"byte_size");
            boolean resume=Boolean.TRUE.equals(policy.get("resume"));
            String etag="\""+Db.str(file,"hash")+"\"";
            response.setHeader("Cache-Control","private, no-store");
            response.setHeader("X-Content-Type-Options","nosniff");
            response.setHeader("Accept-Ranges",resume?"bytes":"none");
            response.setHeader("ETag",etag);
            int[] segment={0,size-1};
            if(resume && range!=null && (ifRange==null || ifRange.equals(etag))) {
                try { segment=range(range,size); }
                catch(IllegalArgumentException e) {
                    response.setStatus(416);
                    response.setHeader("Content-Range","bytes */"+size);
                    return;
                }
                response.setStatus(206);
                response.setHeader("Content-Range","bytes "+segment[0]+"-"+segment[1]+"/"+size);
            }
            String name=ops.json.read(Db.str(file,"names")).get(0).asText();
            response.setHeader("Content-Disposition",ContentDisposition.attachment().filename(name,StandardCharsets.UTF_8).build().toString());
            response.setContentType("application/octet-stream");
            response.setContentLength(segment[1]-segment[0]+1);
            long bytesPerSecond=Db.num(policy,"max_mbps")*125000/Db.num(policy,"concurrency");
            var output=response.getOutputStream();
            long started=System.nanoTime();
            for(int at=segment[0];at<=segment[1];) {
                var row=ops.db.one("SELECT content FROM resource_cache_chunk WHERE school_id=? AND hash=? AND chunk_index=?",
                    ops.school.id(),hash,at/CHUNK);
                if(row==null) throw new IOException("Missing cache chunk");
                byte[] part=Base64.getDecoder().decode(Db.str(row,"content"));
                int amount=Math.min(part.length-at%CHUNK,segment[1]-at+1);
                long wait=(at+amount-segment[0])*1_000_000_000L/bytesPerSecond-(System.nanoTime()-started);
                if(wait>0) try { TimeUnit.NANOSECONDS.sleep(wait); }
                catch(InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Download interrupted",e); }
                output.write(part,at%CHUNK,amount);
                at+=amount;
            }
        } finally {
            synchronized(this) {
                downloads.computeIfPresent(hash,(key,count)->count==1?null:count-1);
            }
        }
    }
    static int[] range(String range,int size) {
        if(!range.matches("bytes=(?:[0-9]{1,18}-[0-9]{0,18}|-[0-9]{1,18})")) throw new IllegalArgumentException();
        String[] fields=range.substring(6).split("-",-1);
        long start=fields[0].isEmpty()?Math.max(0,size-Long.parseLong(fields[1])):Long.parseLong(fields[0]);
        long end=fields[0].isEmpty() || fields[1].isEmpty()?size-1:Math.min(size-1,Long.parseLong(fields[1]));
        if(start>end) throw new IllegalArgumentException();
        return new int[]{(int)start,(int)end};
    }
    private static boolean withinWindow(String start,String end) {
        if(start.equals(end)) return true;
        String now=LocalTime.now(ZoneId.of("Asia/Shanghai")).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
        return start.compareTo(end)<0?now.compareTo(start)>=0 && now.compareTo(end)<0:now.compareTo(start)>=0 || now.compareTo(end)<0;
    }
    private static String clock(JsonNode body,String field) {
        String value=OpsSupport.text(body,field,5);
        if(!value.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]")) throw ApiException.invalid("下载时段无效");
        return value;
    }
    private void writeRole(String actor) {
        if(!Set.of("ADMIN","OPERATOR").contains(ops.activeRole(actor))) throw ApiException.denied();
    }
    private static ApiException missing() { return new ApiException(404,"E_NOT_FOUND","缓存文件不存在"); }
}
