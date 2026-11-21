package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.audit.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.util.*;

@Service
public class HealthService {
    private final OpsSupport o; private final AuditService audit;
    public HealthService(OpsSupport o,AuditService audit) { this.o=o; this.audit=audit; }
    public record Finding(String code,String severity,String summary,int deduction) {}
    public static List<Finding> evaluate(boolean online,long seen,long now,JsonNode metrics,long failures) {
        List<Finding> findings=new ArrayList<>(); boolean fresh=online && seen>0 && now-seen<=180000;
        if(!fresh) findings.add(new Finding("OFFLINE","WARNING","设备离线或心跳超过3分钟，资源指标不参与评分",30));
        if(fresh && metrics.path("storageFreeMB").isNumber() && metrics.path("storageFreeMB").doubleValue()>=0 && metrics.path("storageFreeMB").doubleValue()<2048) findings.add(new Finding("LOW_DISK","CRITICAL","剩余存储空间小于2048MB",25));
        if(fresh && metrics.path("memoryFreeMB").isNumber() && metrics.path("memoryFreeMB").doubleValue()>=0 && metrics.path("memoryFreeMB").doubleValue()<512) findings.add(new Finding("LOW_MEMORY","WARNING","剩余内存小于512MB",15));
        if(failures>=3) findings.add(new Finding("COMMAND_FAILURES","WARNING","近24小时失败或过期指令达到3条",20)); return findings;
    }
    @Transactional public Object scan(String actor) {
        o.lockSchool(); long now=Db.now();
        int count=0,deviceCount=0; String after="";
        while(true) {
        var devices=o.db.list("SELECT d.*,(SELECT COUNT(*) FROM command_target c WHERE c.device_id=d.id AND c.status IN ('FAILED','EXPIRED') AND c.finished_at>=?) AS failures FROM device d WHERE d.school_id=? AND d.id>? ORDER BY d.id LIMIT 200",now-86400000,o.school.id(),after);
        if(devices.isEmpty())break;
        for(var device:devices) {
            deviceCount++;after=Db.str(device,"id");
            String id=Db.str(device,"id"); List<Finding> findings=evaluate(Boolean.TRUE.equals(device.get("online")),Db.num(device,"last_seen_at"),now,o.json.read(Db.str(device,"metrics")),Db.num(device,"failures"));
            Set<String> active=new HashSet<>();
            for(var f:findings) {
                active.add(f.code); count++;
                var prior=o.db.one("SELECT * FROM health_issue WHERE device_id=? AND rule_code=? FOR UPDATE",id,f.code); String issue=prior==null?Db.id():Db.str(prior,"id");
                if(prior==null) {
                    o.db.update("INSERT INTO health_issue(id,school_id,device_id,rule_code,severity,state,summary,opened_at,last_seen_at) VALUES(?,?,?,?,?,'OPEN',?,?,?)",issue,o.school.id(),id,f.code,f.severity,f.summary,now,now); event(issue,"OPEN",actor);
                } else if(Db.str(prior,"state").equals("RESOLVED")) {
                    o.db.update("UPDATE health_issue SET state='OPEN',severity=?,summary=?,opened_at=?,last_seen_at=?,resolved_at=NULL,acknowledged_by=NULL,acknowledged_at=NULL WHERE id=?",f.severity,f.summary,now,now,issue); event(issue,"OPEN",actor);
                } else o.db.update("UPDATE health_issue SET severity=?,summary=?,last_seen_at=? WHERE id=?",f.severity,f.summary,now,issue);
            }
            for(var prior:o.db.list("SELECT * FROM health_issue WHERE device_id=? AND state<>'RESOLVED'",id)) if(!active.contains(Db.str(prior,"rule_code"))) {
                String code=Db.str(prior,"rule_code");
                // 离线或新心跳未带该指标，不把旧资源告警误报为已恢复。
                if(Set.of("LOW_DISK","LOW_MEMORY").contains(code)) {
                    var metrics=o.json.read(Db.str(device,"metrics")); String key=code.equals("LOW_DISK")?"storageFreeMB":"memoryFreeMB";
                    if(active.contains("OFFLINE") || !metrics.path(key).isNumber() || metrics.path(key).doubleValue()<0) continue;
                }
                String issue=Db.str(prior,"id"); o.db.update("UPDATE health_issue SET state='RESOLVED',resolved_at=? WHERE id=?",now,issue); event(issue,"RESOLVED",actor);
            }
        }
        }
        if(!actor.equals("health-scanner")) audit.record(actor,"HEALTH_SCAN",o.school.id(),"SUCCESS");
        return Map.of("devices",deviceCount,"findings",count,"scannedAt",now);
    }
    private void event(String issue,String state,String actor) { o.db.update("INSERT INTO health_issue_event(id,issue_id,state,actor,created_at) VALUES(?,?,?,?,?)",Db.id(),issue,state,actor,Db.now()); }
    public Object issues(String state,int offset,int limit) {
        OpsSupport.page(offset,limit); if(!Set.of("ALL","OPEN","ACKNOWLEDGED","RESOLVED").contains(state)) throw ApiException.invalid("异常状态无效");
        String from=" FROM health_issue h JOIN device d ON d.id=h.device_id WHERE h.school_id=? AND (?='ALL' OR h.state=?)";
        return Map.of("items",o.db.list("SELECT h.*,d.sn,d.name AS device_name,d.online,d.last_seen_at AS heartbeat_at"+from+" ORDER BY CASE h.state WHEN 'OPEN' THEN 0 WHEN 'ACKNOWLEDGED' THEN 1 ELSE 2 END,h.last_seen_at DESC,h.id LIMIT ? OFFSET ?",o.school.id(),state,state,limit,offset),"total",o.db.count("SELECT COUNT(*)"+from,o.school.id(),state,state));
    }
    public Object detail(String id) { return Map.of("issue",o.row("health_issue",id,false),"events",o.db.list("SELECT * FROM health_issue_event WHERE issue_id=? ORDER BY created_at,id",id)); }
    @Transactional public Object acknowledge(String id,String actor) {
        o.lockSchool(); var row=o.row("health_issue",id,true);
        if(Db.str(row,"state").equals("RESOLVED")) throw new ApiException(409,"E_ISSUE_RESOLVED","异常已恢复");
        if(Db.str(row,"state").equals("OPEN")) { o.db.update("UPDATE health_issue SET state='ACKNOWLEDGED',acknowledged_by=?,acknowledged_at=? WHERE id=?",actor,Db.now(),id); event(id,"ACKNOWLEDGED",actor); audit.record(actor,"HEALTH_ACK",id,"SUCCESS"); }
        return detail(id);
    }
    public Object scores(int offset,int limit) {
        OpsSupport.page(offset,limit); long now=Db.now();
        var rows=o.db.list("SELECT d.id,d.name,d.sn,d.online,d.last_seen_at,d.metrics,(SELECT COUNT(*) FROM command_target c WHERE c.device_id=d.id AND c.status IN ('FAILED','EXPIRED') AND c.finished_at>=?) AS failures FROM device d WHERE d.school_id=? ORDER BY d.sn,d.id LIMIT ? OFFSET ?",now-86400000,o.school.id(),limit,offset);
        List<Object> items=new ArrayList<>();
        for(var row:rows) { var copy=new LinkedHashMap<>(row); var metrics=o.json.read(Db.str(row,"metrics")); var f=evaluate(Boolean.TRUE.equals(row.get("online")),Db.num(row,"last_seen_at"),now,metrics,Db.num(row,"failures")); copy.put("score",Math.max(0,100-f.stream().mapToInt(Finding::deduction).sum())); copy.put("findings",f); copy.remove("metrics"); copy.put("resourceMetricsAvailable",metrics.path("storageFreeMB").isNumber() || metrics.path("memoryFreeMB").isNumber()); items.add(copy); }
        return Map.of("items",items,"total",o.db.count("SELECT COUNT(*) FROM device WHERE school_id=?",o.school.id()),"generatedAt",now,"rules",Map.of("OFFLINE",30,"LOW_DISK",25,"LOW_MEMORY",15,"COMMAND_FAILURES",20));
    }
}
