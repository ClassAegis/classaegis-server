package io.github.classaegis.server.campus;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.auth.*;
import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.common.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class DiagnosticService {
    public static final int REPORT_BYTES=256*1024;
    private final Db db; private final Json json; private final SchoolContext school; private final CommandService commands; private final AuditService audit;
    private final long budget,retention;
    public DiagnosticService(Db db,Json json,SchoolContext school,CommandService commands,AuditService audit,
        @Value("${sp.diagnostics.max-stored-bytes:67108864}") long budget,@Value("${sp.diagnostics.retention-days:14}") long days) {
        if(budget<REPORT_BYTES || days<1 || days>365) throw new IllegalArgumentException("invalid diagnostics limits");
        this.db=db; this.json=json; this.school=school; this.commands=commands; this.audit=audit; this.budget=budget; this.retention=days*86400000;
    }
    @Transactional public Object request(String deviceId,String actor) {
        var device=db.one("SELECT capabilities FROM device WHERE id=? AND school_id=? FOR UPDATE",deviceId,school.id());
        if(device==null) throw CampusValidation.missing("device");
        boolean supported=false; for(var cap:json.read(Db.str(device,"capabilities"))) if("DIAGNOSTICS_COLLECT".equals(cap.asText())) supported=true;
        if(!supported) throw new ApiException(409,"E_CAPABILITY_REQUIRED","device has not advertised DIAGNOSTICS_COLLECT");
        if(db.count("SELECT COUNT(*) FROM diagnostic_request WHERE device_id=? AND created_at>?",deviceId,Db.now()-60000)>0) throw new ApiException(429,"E_RATE_LIMIT","one diagnostic request per device per minute");
        String id=Db.id(); long now=Db.now(),expires=now+600000;
        var task=commands.create(List.of(deviceId),"DIAGNOSTICS_COLLECT",json.read(json.write(Map.of("requestId",id))),expires,actor,null,null,true);
        db.update("INSERT INTO diagnostic_request(id,school_id,device_id,task_id,created_at,expires_at) VALUES(?,?,?,?,?,?)",id,school.id(),deviceId,task.get("taskId"),now,expires);
        audit.record(actor,"DIAGNOSTIC_REQUEST",id,"SUCCESS"); return Map.of("requestId",id,"taskId",task.get("taskId"),"expiresAt",expires);
    }
    @Transactional public Object submit(String deviceId,JsonNode body) {
        CampusValidation.object(body,"reportId","requestId","summary","report");
        String id=CampusValidation.uuid(body,"reportId"),requestId=CampusValidation.uuid(body,"requestId");
        String summary=DiagnosticPrivacy.redact(CampusValidation.text(body,"summary",256)),report=CampusValidation.text(body,"report",REPORT_BYTES);
        if(report.getBytes(StandardCharsets.UTF_8).length>REPORT_BYTES) throw ApiException.invalid("diagnostic report exceeds 256KiB");
        report=DiagnosticPrivacy.redact(report); int size=report.getBytes(StandardCharsets.UTF_8).length;
        if(size>REPORT_BYTES) throw ApiException.invalid("redacted report exceeds 256KiB");
        String hash=Secrets.hash(json.write(Map.of("summary",summary,"report",report)));
        // 串行化校内存储预算，不依赖 Redis；报告从不进入云 outbox。
        db.one("SELECT id FROM school WHERE id=? FOR UPDATE",school.id());
        var request=db.one("SELECT * FROM diagnostic_request WHERE id=? AND device_id=? AND school_id=?",requestId,deviceId,school.id());
        if(request==null) throw CampusValidation.missing("diagnostic request");
        var existing=db.one("SELECT id,device_id,content_hash FROM diagnostic_report WHERE request_id=? OR id=?",requestId,id);
        if(existing!=null) {
            if(!id.equals(Db.str(existing,"id")) || !deviceId.equals(Db.str(existing,"device_id")) || !hash.equals(Db.str(existing,"content_hash"))) throw CampusValidation.conflict("report identity reused");
            return Map.of("reportId",id,"accepted",true);
        }
        // 允许已采集报告断网后补传，最长七天；不再次执行采集动作。
        if(Db.now()>Db.num(request,"expires_at")+7*86400000L) throw ApiException.invalid("diagnostic request too old");
        db.update("INSERT INTO diagnostic_report(id,school_id,device_id,request_id,content_hash,summary,report,size_bytes,created_at) VALUES(?,?,?,?,?,?,?,?,?)",id,school.id(),deviceId,requestId,hash,summary,report,size,Db.now());
        prune(); audit.record(deviceId,"DIAGNOSTIC_REPORT",id,"SUCCESS"); return Map.of("reportId",id,"accepted",true);
    }
    public Object list(String deviceId,int offset,int limit) {
        CampusValidation.page(offset,limit);
        String query="SELECT r.id,r.device_id,r.request_id,r.summary,r.size_bytes,r.created_at,d.name,d.sn FROM diagnostic_report r JOIN device d ON d.id=r.device_id WHERE r.school_id=?";
        return deviceId==null?db.list(query+" ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",school.id(),limit,offset):db.list(query+" AND r.device_id=? ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",school.id(),deviceId,limit,offset);
    }
    public Object requests(String deviceId,int offset,int limit) {
        CampusValidation.page(offset,limit);
        String query="SELECT r.id,r.device_id,r.task_id,r.created_at,r.expires_at,d.name,d.sn,t.status command_status,t.error,p.id report_id FROM diagnostic_request r JOIN device d ON d.id=r.device_id JOIN command_target t ON t.task_id=r.task_id AND t.device_id=r.device_id LEFT JOIN diagnostic_report p ON p.request_id=r.id WHERE r.school_id=?";
        return deviceId==null?db.list(query+" ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",school.id(),limit,offset):db.list(query+" AND r.device_id=? ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",school.id(),deviceId,limit,offset);
    }
    public Object detail(String id) {
        var row=db.one("SELECT * FROM diagnostic_report WHERE id=? AND school_id=?",id,school.id()); if(row==null) throw CampusValidation.missing("diagnostic report"); return row;
    }
    @Transactional @Scheduled(initialDelay=60000,fixedDelay=3600000) public void cleanup() {
        db.one("SELECT id FROM school WHERE id=? FOR UPDATE",school.id()); prune();
        db.update("DELETE FROM configuration_preview WHERE expires_at<?",Db.now()-86400000);
    }
    private void prune() {
        db.update("DELETE FROM diagnostic_report WHERE school_id=? AND created_at<?",school.id(),Db.now()-retention);
        long used=db.count("SELECT COALESCE(SUM(size_bytes),0) FROM diagnostic_report WHERE school_id=?",school.id());
        while(used>budget) {
            var oldest=db.one("SELECT id,size_bytes FROM diagnostic_report WHERE school_id=? ORDER BY created_at,id LIMIT 1",school.id());
            if(oldest==null) break; db.update("DELETE FROM diagnostic_report WHERE id=?",oldest.get("id")); used-=Db.num(oldest,"size_bytes");
        }
    }
}
