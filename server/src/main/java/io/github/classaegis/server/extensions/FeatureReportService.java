package io.github.classaegis.server.extensions;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.operations.OpsSupport;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.util.*;

@Service
public class FeatureReportService {
    private final FeatureSupport f; private final CommandService commands;
    public FeatureReportService(FeatureSupport f,CommandService commands) { this.f=f;this.commands=commands; }
    @Transactional public Object submit(String device,JsonNode b) {
        FeatureSchema.object(b,"reportId","kind","occurredAt","data");
        String id=OpsSupport.requestId(FeatureSchema.text(b,"reportId",36)),kind=FeatureSchema.choice(b,"kind",Set.of("USAGE","INVENTORY","RISK","NETWORK","WINDOW","USB"));
        long ts=FeatureSchema.number(b,"occurredAt",0,4102444800000L);
        // 证据引用与素材删除共用学校锁，其他报告仅按设备串行。
        if(kind.equals("RISK") && !b.path("data").path("evidenceRef").asText().isEmpty())f.lock();
        f.db.one("SELECT id FROM device WHERE id=? AND school_id=? FOR UPDATE",device,f.school.id());
        var prior=f.db.one("SELECT * FROM feature_report WHERE id=?",id);
        if(prior!=null) {
            if(!Db.str(prior,"device_id").equals(device) || !Db.str(prior,"school_id").equals(f.school.id()) || !Db.str(prior,"request_hash").equals(f.digest(b))) throw new ApiException(409,"E_REPORT_CONFLICT","报告标识已使用且内容不同");
            return Map.of("reportId",id,"accepted",true);
        }
        if(ts<Db.now()-30L*86400000 || ts>Db.now()+300000)throw ApiException.invalid("新报告时间须在过去30天至未来5分钟内");
        var p=b.path("data");validate(kind,p);
        if(kind.equals("RISK") && !p.path("evidenceRef").asText().isEmpty() && f.db.count("SELECT COUNT(*) FROM feature_asset WHERE id=? AND school_id=? AND device_id=? AND kind='RISK_EVIDENCE'",p.path("evidenceRef").asText(),f.school.id(),device)!=1)throw ApiException.invalid("风险证据素材不存在或归属不符");
        if(kind.equals("USAGE") && !p.path("teacherId").asText().isEmpty()) f.row("feature_teacher",p.path("teacherId").asText(),false);
        if(Set.of("NETWORK","WINDOW").contains(kind)) target(device,p.path("taskId").asText(),kind.equals("NETWORK")?"NETWORK_PROBE":"POPUP_PICK_WINDOW");
        f.db.update("INSERT INTO feature_report(id,school_id,device_id,kind,request_hash,body,occurred_at,received_at) VALUES(?,?,?,?,?,?,?,?)",id,f.school.id(),device,kind,f.digest(b),f.json.write(p),ts,Db.now());
        if(kind.equals("INVENTORY")) {
            var current=f.db.one("SELECT generation_at FROM feature_inventory WHERE device_id=?",device);
            if(current==null || ts>Db.num(current,"generation_at")) f.db.update("INSERT INTO feature_inventory(device_id,school_id,report_id,generation_at,platform,os_version,license_status,apps) VALUES(?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE report_id=VALUES(report_id),generation_at=VALUES(generation_at),platform=VALUES(platform),os_version=VALUES(os_version),license_status=VALUES(license_status),apps=VALUES(apps)",device,f.school.id(),id,ts,p.path("platform").asText(),p.path("osVersion").asText(),p.path("licenseStatus").asText(),f.json.write(p.path("apps")));
        }
        if(kind.equals("RISK")) alerts(id,device,p);
        if(Set.of("NETWORK","WINDOW").contains(kind)) {
            var t=target(device,p.path("taskId").asText(),kind.equals("NETWORK")?"NETWORK_PROBE":"POPUP_PICK_WINDOW");
            commands.receipt(Db.str(f.device(device),"sn"),f.json.mapper.valueToTree(Map.of("msgId",Db.str(t,"msg_id"),"status","SUCCESS","ts",ts,"result",p)));
        }
        return Map.of("reportId",id,"accepted",true);
    }
    static void validate(String kind,JsonNode p) {
        switch(kind) {
            case "USAGE" -> {
                FeatureSchema.object(p,"teacherId","subject","durationSeconds","useCount","blockedCount");FeatureSchema.optional(p,"teacherId",36);FeatureSchema.text(p,"subject",64);
                FeatureSchema.integer(p,"durationSeconds",0,86400);FeatureSchema.integer(p,"useCount",0,100000);FeatureSchema.integer(p,"blockedCount",0,100000);
            }
            case "INVENTORY" -> {
                FeatureSchema.object(p,"platform","osVersion","licenseStatus","apps");FeatureSchema.choice(p,"platform",Set.of("Windows","Linux"));FeatureSchema.text(p,"osVersion",128);FeatureSchema.choice(p,"licenseStatus",Set.of("ACTIVATED","UNLICENSED","UNKNOWN","NOT_APPLICABLE"));
                if(!p.path("apps").isArray() || p.path("apps").size()>500) throw ApiException.invalid("每份软件清单最多500项");
                var ids=new HashSet<String>();for(var a:p.path("apps")) {
                    FeatureSchema.object(a,"appId","name","version","publisher","running","compliant");
                    if(!ids.add(FeatureSchema.text(a,"appId",128))) throw ApiException.invalid("软件标识重复");
                    FeatureSchema.text(a,"name",128);FeatureSchema.optional(a,"version",64);FeatureSchema.optional(a,"publisher",128);FeatureSchema.bool(a,"running");FeatureSchema.bool(a,"compliant");
                }
            }
            case "RISK" -> {
                FeatureSchema.object(p,"category","level","confidence","summary","appId","domain","evidenceRef");
                FeatureSchema.choice(p,"category",FeatureSchema.CATEGORIES);FeatureSchema.choice(p,"level",Set.of("LOW","MEDIUM","HIGH"));FeatureSchema.decimal(p,"confidence",0,1);
                FeatureSchema.text(p,"summary",200);FeatureSchema.optional(p,"appId",128);FeatureSchema.optional(p,"evidenceRef",128);
                String domain=FeatureSchema.optional(p,"domain",253);if(!domain.isEmpty() && !domain.matches("[a-zA-Z0-9.-]+")) throw ApiException.invalid("仅接收域名摘要，不接收完整网址");
            }
            case "NETWORK" -> {
                FeatureSchema.object(p,"taskId","bandwidthMbps","jitterMs","lossPercent");OpsSupport.requestId(FeatureSchema.text(p,"taskId",36));
                FeatureSchema.decimal(p,"bandwidthMbps",0,100000);FeatureSchema.decimal(p,"jitterMs",0,60000);FeatureSchema.decimal(p,"lossPercent",0,100);
            }
            case "WINDOW" -> {
                FeatureSchema.object(p,"taskId","process","title","className","windowId");OpsSupport.requestId(FeatureSchema.text(p,"taskId",36));
                FeatureSchema.text(p,"process",128);FeatureSchema.optional(p,"title",200);FeatureSchema.optional(p,"className",128);FeatureSchema.text(p,"windowId",128);
            }
            case "USB" -> {
                FeatureSchema.object(p,"hardwareModel","connected","port");FeatureSchema.text(p,"hardwareModel",128);FeatureSchema.bool(p,"connected");FeatureSchema.text(p,"port",64);
            }
            default -> throw ApiException.invalid("未知报告类型");
        }
    }
    Map<String,Object> target(String device,String task,String type) {
        var t=f.db.one("SELECT t.msg_id,t.status FROM command_target t JOIN command_task k ON k.id=t.task_id WHERE t.device_id=? AND t.task_id=? AND k.school_id=? AND k.type=?",device,task,f.school.id(),type);
        if(t==null) throw ApiException.denied();return t;
    }
    @Transactional public Object receipt(String device,JsonNode b) {
        FeatureSchema.object(b,"reportId","occurredAt","taskId","status","errorCode");String task=OpsSupport.requestId(FeatureSchema.text(b,"taskId",36));
        String id=OpsSupport.requestId(FeatureSchema.text(b,"reportId",36));long ts=FeatureSchema.number(b,"occurredAt",0,4102444800000L);
        String state=FeatureSchema.choice(b,"status",Set.of("EXECUTING","PROGRESS","SUCCESS","FAILED")),code=FeatureSchema.optional(b,"errorCode",64);
        if(!code.isEmpty() && !code.matches("E_[A-Z0-9_]+")) throw ApiException.invalid("只接收结构化错误代码");
        f.db.one("SELECT id FROM device WHERE id=? AND school_id=? FOR UPDATE",device,f.school.id());
        var prior=f.db.one("SELECT * FROM feature_report WHERE id=?",id);
        if(prior!=null) {
            if(!Db.str(prior,"device_id").equals(device) || !Db.str(prior,"kind").equals("COMMAND_RECEIPT") || !Db.str(prior,"request_hash").equals(f.digest(b)))throw new ApiException(409,"E_REPORT_CONFLICT","回执标识已使用且内容不同");
            return Map.of("reportId",id,"accepted",true);
        }
        if(ts<Db.now()-30L*86400000 || ts>Db.now()+300000)throw ApiException.invalid("新回执时间须在过去30天至未来5分钟内");
        var t=f.db.one("SELECT t.msg_id FROM command_target t JOIN feature_request r ON r.task_id=t.task_id WHERE t.device_id=? AND t.task_id=? AND r.school_id=?",device,task,f.school.id());
        if(t==null) throw ApiException.denied();
        f.db.update("INSERT INTO feature_report(id,school_id,device_id,kind,request_hash,body,occurred_at,received_at) VALUES(?,?,?,?,?,?,?,?)",id,f.school.id(),device,"COMMAND_RECEIPT",f.digest(b),f.json.write(b),ts,Db.now());
        commands.receipt(Db.str(f.device(device),"sn"),f.json.mapper.valueToTree(Map.of("msgId",Db.str(t,"msg_id"),"status",state,"ts",ts,"result",Map.of(),"error",Map.of("code",code))));
        return Map.of("reportId",id,"accepted",true);
    }
    void alerts(String report,String device,JsonNode data) {
        String level=data.path("level").asText();var recipients=new HashSet<String>();
        for(var policy:f.db.list("SELECT config,device_ids FROM feature_policy WHERE school_id=? AND feature='risk' AND enabled=TRUE",f.school.id())) {
            var ids=f.json.read(Db.str(policy,"device_ids"));boolean matches=false;for(var n:ids)if(n.asText().equals(device))matches=true;
            var config=f.json.read(Db.str(policy,"config"));boolean category=false;for(var n:config.path("categories"))if(n.asText().equals(data.path("category").asText()))category=true;
            if(!matches || !category || data.path("confidence").doubleValue()*100<config.path("threshold").intValue())continue;
            for(var n:config.path("recipients").path(level))recipients.add(n.asText());
        }
        for(String user:recipients) {
            if(f.db.count("SELECT COUNT(*) FROM sys_user WHERE id=? AND school_id=? AND enabled=TRUE",user,f.school.id())==0)continue;
            var profile=f.db.one("SELECT config FROM feature_profile WHERE user_id=? AND school_id=?",user,f.school.id());
            if(profile!=null) {var p=f.json.read(Db.str(profile,"config"));if(!p.path("riskNotifications").asBoolean() || severity(level)<severity(p.path("minLevel").asText()))continue;}
            f.db.update("INSERT IGNORE INTO feature_alert(id,school_id,user_id,report_id,level,created_at) VALUES(?,?,?,?,?,?)",Db.id(),f.school.id(),user,report,level,Db.now());
        }
    }
    static int severity(String level) { return switch(level) {case "HIGH"->3;case "MEDIUM"->2;default->1;}; }
    public Object inventory(String device,int offset,int limit) {
        OpsSupport.page(offset,limit);if(!device.isEmpty())f.device(device);
        return f.page(f.db.list("SELECT i.*,d.sn,d.name FROM feature_inventory i JOIN device d ON d.id=i.device_id WHERE i.school_id=? AND (?='' OR i.device_id=?) ORDER BY i.generation_at DESC,i.device_id LIMIT ? OFFSET ?",f.school.id(),device,device,limit,offset),f.db.count("SELECT COUNT(*) FROM feature_inventory WHERE school_id=? AND (?='' OR device_id=?)",f.school.id(),device,device),offset,limit);
    }
    public Object reports(String kind,String device,int offset,int limit) {
        OpsSupport.page(offset,limit);if(!Set.of("USAGE","INVENTORY","RISK","NETWORK","WINDOW","USB").contains(kind))throw ApiException.invalid("报告类型无效");if(!device.isEmpty())f.device(device);
        return f.page(f.db.list("SELECT r.*,d.name,d.sn,v.decision,v.note,v.actor AS reviewed_by,v.created_at AS reviewed_at FROM feature_report r JOIN device d ON d.id=r.device_id LEFT JOIN feature_risk_review v ON v.report_id=r.id WHERE r.school_id=? AND r.kind=? AND (?='' OR r.device_id=?) ORDER BY r.occurred_at DESC,r.id LIMIT ? OFFSET ?",f.school.id(),kind,device,device,limit,offset),f.db.count("SELECT COUNT(*) FROM feature_report WHERE school_id=? AND kind=? AND (?='' OR device_id=?)",f.school.id(),kind,device,device),offset,limit);
    }
    @Transactional public Object review(String id,JsonNode b,String actor) {
        FeatureSchema.object(b,"decision","note");f.user(actor);var r=f.row("feature_report",id,true);if(!Db.str(r,"kind").equals("RISK")) throw ApiException.invalid("仅风险事件可复核");
        String decision=FeatureSchema.choice(b,"decision",Set.of("CONFIRMED","FALSE_POSITIVE","IGNORED")),note=FeatureSchema.text(b,"note",500);
        var old=f.db.one("SELECT * FROM feature_risk_review WHERE report_id=? FOR UPDATE",id);
        if(old!=null) {if(!Db.str(old,"decision").equals(decision) || !Db.str(old,"note").equals(note))throw new ApiException(409,"E_REVIEW_FINAL","已复核事件不可覆盖");return old;}
        f.db.update("INSERT INTO feature_risk_review(report_id,school_id,decision,note,actor,created_at) VALUES(?,?,?,?,?,?)",id,f.school.id(),decision,note,actor,Db.now());
        f.audit.record(actor,"FEATURE_RISK_REVIEW",id,decision);return f.db.one("SELECT * FROM feature_risk_review WHERE report_id=?",id);
    }
    public Object analytics(String dimension,long from,long to,int offset,int limit) {
        OpsSupport.page(offset,limit);if(from<0 || to<=from || to-from>366L*86400000)throw ApiException.invalid("统计时间范围为1毫秒至366天");
        String group=switch(dimension) {case "teacher"->"COALESCE(NULLIF(JSON_UNQUOTE(JSON_EXTRACT(r.body,'$.teacherId')),''),'unknown')";case "subject"->"JSON_UNQUOTE(JSON_EXTRACT(r.body,'$.subject'))";case "device"->"r.device_id";default->throw ApiException.invalid("统计维度无效");};
        String label=switch(dimension) {case "teacher"->"COALESCE(MAX(t.name),'未关联教师')";case "subject"->group;default->"MAX(d.name)";};
        String base=" FROM feature_report r JOIN device d ON d.id=r.device_id LEFT JOIN feature_teacher t ON t.id=JSON_UNQUOTE(JSON_EXTRACT(r.body,'$.teacherId')) AND t.school_id=r.school_id WHERE r.school_id=? AND r.kind='USAGE' AND r.occurred_at>=? AND r.occurred_at<? GROUP BY "+group;
        var rows=f.db.list("SELECT "+group+" AS dimension_id,"+label+" AS label,SUM(CAST(JSON_EXTRACT(r.body,'$.durationSeconds') AS UNSIGNED)) AS duration_seconds,SUM(CAST(JSON_EXTRACT(r.body,'$.useCount') AS UNSIGNED)) AS use_count,SUM(CAST(JSON_EXTRACT(r.body,'$.blockedCount') AS UNSIGNED)) AS blocked_count,COUNT(*) AS samples"+base+" ORDER BY duration_seconds DESC,dimension_id LIMIT ? OFFSET ?",f.school.id(),from,to,limit,offset);
        return f.page(rows,f.db.count("SELECT COUNT(*) FROM (SELECT "+group+base+") s",f.school.id(),from,to),offset,limit);
    }
}
