package io.github.classaegis.server.operations;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.command.CommandProtocol;
import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.common.ApiException;
import io.github.classaegis.server.common.Db;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class PreflightService {
    private static final ZoneId CAMPUS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final long PROBE_WINDOW = 120000;
    private final OpsSupport ops;
    private final CommandService commands;
    private final SchoolCalendar calendar;
    private final WorkOrderService orders;
    private final AuditService audit;

    public PreflightService(OpsSupport ops,CommandService commands,SchoolCalendar calendar,WorkOrderService orders,AuditService audit) {
        this.ops=ops;
        this.commands=commands;
        this.calendar=calendar;
        this.orders=orders;
        this.audit=audit;
    }

    public Object list(int offset,int limit) {
        OpsSupport.page(offset,limit);
        return ops.db.list("""
            SELECT r.id,r.created_at,u.display_name AS started_by,
              JSON_LENGTH(r.device_snapshot) AS device_count
            FROM preflight_run r JOIN sys_user u ON u.id=r.started_by
            WHERE r.school_id=? ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?
            """,ops.school.id(),limit,offset);
    }

    static void validateChecks(JsonNode body) {
        boolean network=OpsSupport.bool(body,"network"), audio=OpsSupport.bool(body,"audio");
        boolean disk=OpsSupport.bool(body,"disk"), client=OpsSupport.bool(body,"client");
        if(!network && !audio && !disk && !client) throw ApiException.invalid("请选择至少一个检查项");
        OpsSupport.integer(body,"diskMin",1,1024);
        OpsSupport.integer(body,"latencyMax",1,120000);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> start(JsonNode body,String actor) {
        checkWriter(actor);
        String key=OpsSupport.requestId(OpsSupport.text(body,"requestId",36));
        validateChecks(body);
        String hash=Secrets.hash(CommandProtocol.canonicalPayload(ops.json.write(body)));
        String school=ops.school.id();
        ops.lockSchool();
        var previous=ops.db.one("SELECT id,request_hash FROM preflight_run WHERE school_id=? AND started_by=? AND request_id=? FOR UPDATE",school,actor,key);
        if(previous!=null) {
            if(!hash.equals(Db.str(previous,"request_hash"))) throw new ApiException(409,"E_REQUEST_CONFLICT","检查标识已用于不同内容");
            return detail(Db.str(previous,"id"));
        }
        long now=Db.now();
        var devices=ops.deviceSnapshot(body.path("deviceIds"));
        var entry=calendar.on(LocalDate.now(CAMPUS_ZONE));
        boolean skipped=entry!=null && "HOLIDAY".equals(entry.get("type"));
        List<String> online=devices.stream()
            .filter(device->Boolean.TRUE.equals(device.get("online")) && fresh(Db.num(device,"last_seen_at"),now))
            .map(device->Db.str(device,"id")).toList();
        String info=null, sound=null;
        if(!skipped && !online.isEmpty()) {
            if(body.path("network").asBoolean() || body.path("disk").asBoolean()) info=probe(online,"DEVICE_INFO",actor);
            if(body.path("audio").asBoolean()) sound=probe(online,"AUDIO_LIST_DEVICES",actor);
        }
        String id=Db.id();
        var definition=Map.of("network",body.path("network"),"audio",body.path("audio"),"disk",body.path("disk"),
            "client",body.path("client"),"diskMin",body.path("diskMin"),"latencyMax",body.path("latencyMax"),"skipped",skipped);
        ops.db.update("""
            INSERT INTO preflight_run (id,school_id,started_by,request_id,request_hash,created_at,definition,device_snapshot,info_task_id,audio_task_id)
            VALUES (?,?,?,?,?,?,?,?,?,?)
            """,id,school,actor,key,hash,now,ops.json.write(definition),ops.json.write(devices),info,sound);
        audit.record(actor,"PREFLIGHT_START",id,skipped?"SKIPPED":"CREATED");
        return detail(id);
    }

    public Map<String,Object> detail(String id) {
        var run=ops.db.one("SELECT * FROM preflight_run WHERE id=? AND school_id=?",id,ops.school.id());
        if(run==null) throw new ApiException(404,"E_NOT_FOUND","自检记录不存在");
        var config=ops.json.read(Db.str(run,"definition"));
        var info=targets(run.get("info_task_id"));
        var audio=targets(run.get("audio_task_id"));
        long created=Db.num(run,"created_at");
        var results=new ArrayList<Map<String,Object>>();
        for(var device:ops.json.read(Db.str(run,"device_snapshot"))) {
            String deviceId=device.path("id").asText();
            var issues=new ArrayList<String>();
            String state;
            if(config.path("skipped").asBoolean()) {
                state="SKIPPED";
                issues.add("校历休息日");
            } else if(!device.path("online").asBoolean() || !fresh(device.path("last_seen_at").asLong(),created)) {
                state="OFFLINE";
                issues.add("启动时无近期心跳");
            } else {
                boolean waiting=false;
                if(config.path("network").asBoolean() || config.path("disk").asBoolean())
                    waiting=checkInfo(config,info.get(deviceId),issues);
                if(config.path("audio").asBoolean()) waiting=checkAudio(audio.get(deviceId),issues) || waiting;
                state=waiting?"PENDING":issues.isEmpty()?"PASS":"ATTENTION";
            }
            results.add(Map.of("deviceId",deviceId,"name",device.path("name").asText(),"sn",device.path("sn").asText(),
                "state",state,"issues",issues));
        }
        return Map.of("id",id,"createdAt",created,"results",results);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Object report(String id,JsonNode body,String actor) {
        checkWriter(actor);
        String deviceId=OpsSupport.text(body,"deviceId",36);
        String key=OpsSupport.requestId(OpsSupport.text(body,"requestId",36));
        var results=ops.json.read(ops.json.write(detail(id))).path("results");
        for(var result:results) {
            if(!deviceId.equals(result.path("deviceId").asText()) || !Set.of("ATTENTION","OFFLINE").contains(result.path("state").asText())) continue;
            var issues=new ArrayList<String>();
            result.path("issues").forEach(issue->issues.add(issue.asText()));
            return orders.create(ops.json.read(ops.json.write(Map.of("requestId",key,"deviceId",deviceId,
                "title","课前自检发现异常","description",String.join("；",issues),"priority","NORMAL","photos",List.of()))),actor);
        }
        throw ApiException.invalid("仅可将离线或检查异常的设备转报修");
    }

    private boolean checkInfo(JsonNode config,Map<String,Object> target,List<String> issues) {
        if(waiting(target)) return true;
        if(!success(target)) {
            issues.add("设备信息检查未成功");
            return false;
        }
        if(config.path("network").asBoolean() && Db.num(target,"finished_at")-Db.num(target,"created_at")>config.path("latencyMax").asLong())
            issues.add("指令响应时间超过阈值");
        if(config.path("disk").asBoolean()) {
            var disks=ops.json.read(Db.str(target,"result")).path("disks");
            boolean measured=false;
            for(var disk:disks) if(disk.path("freeSpace").isNumber() && disk.path("freeSpace").asLong()>=0) {
                measured=true;
                if(disk.path("freeSpace").asLong()<config.path("diskMin").asLong()*1024*1024*1024)
                    issues.add("磁盘 "+disk.path("deviceId").asText("")+" 可用空间低于阈值");
            }
            if(!measured) issues.add("设备未返回磁盘空间");
        }
        return false;
    }

    private boolean checkAudio(Map<String,Object> target,List<String> issues) {
        if(waiting(target)) return true;
        if(success(target)) {
            for(var device:ops.json.read(Db.str(target,"result")).path("devices"))
                if("OK".equalsIgnoreCase(device.path("status").asText())) return false;
        }
        issues.add("未检测到状态正常的音频设备");
        return false;
    }

    private static boolean success(Map<String,Object> target) {
        return target!=null && "SUCCESS".equals(target.get("status")) && target.get("finished_at")!=null;
    }

    private static boolean waiting(Map<String,Object> target) {
        return target!=null && !CommandService.terminal(Db.str(target,"status")) && Db.num(target,"expires_at")>Db.now();
    }

    private static boolean fresh(long seen,long now) {
        return seen>0 && now-seen<=180000;
    }

    private Map<String,Map<String,Object>> targets(Object taskId) {
        var targets=new HashMap<String,Map<String,Object>>();
        if(taskId!=null) for(var target:ops.db.list("""
            SELECT t.device_id,t.status,t.finished_at,t.result,t.created_at,k.expires_at
            FROM command_target t JOIN command_task k ON k.id=t.task_id WHERE k.id=? AND k.school_id=?
            """,taskId,ops.school.id())) targets.put(Db.str(target,"device_id"),target);
        return targets;
    }

    private String probe(List<String> ids,String type,String actor) {
        return commands.create(ids,type,ops.json.read("{}"),Db.now()+PROBE_WINDOW,actor,null,null,true).get("taskId").toString();
    }

    private void checkWriter(String actor) {
        if(!Set.of("ADMIN","OPERATOR").contains(ops.activeRole(actor))) throw ApiException.denied();
    }
}
