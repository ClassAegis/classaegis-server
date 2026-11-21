package io.github.classaegis.server.operations;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.common.*;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
public class AutomationService {
    private static final Set<String> ACTIVE=Set.of("REMINDING","WAITING");
    private static final String TEACHER_ROOMS="""
        EXISTS (SELECT 1 FROM device_asset a
          JOIN feature_grant g ON g.school_id=a.school_id AND JSON_CONTAINS(g.room_ids,JSON_QUOTE(a.place_id))
          JOIN feature_teacher t ON t.id=g.teacher_id AND t.school_id=g.school_id
          WHERE a.device_id=ar.device_id AND a.school_id=r.school_id AND t.user_id=? AND g.expires_at>?)
        """;
    private final OpsSupport ops;
    private final AuditService audit;
    private final TimetableService timetables;
    private final SchoolCalendar calendar;
    private final CommandService commands;
    private final TransactionTemplate tx;

    public AutomationService(OpsSupport ops,AuditService audit,TimetableService timetables,
                             SchoolCalendar calendar,CommandService commands,TransactionTemplate tx) {
        this.ops=ops;
        this.audit=audit;
        this.timetables=timetables;
        this.calendar=calendar;
        this.commands=commands;
        this.tx=tx;
    }
    public Object rules() {
        var rows=ops.db.list("SELECT * FROM automation_rule WHERE school_id=? ORDER BY updated_at DESC,id LIMIT 100",ops.school.id());
        rows.forEach(row->row.put("definition",ops.json.read(Db.str(row,"definition"))));
        return rows;
    }
    @Transactional
    public Object save(String id,JsonNode body,String actor) {
        requireWriter(actor);
        ops.lockSchool();
        String name=OpsSupport.text(body,"name",80);
        boolean enabled=OpsSupport.bool(body,"enabled");
        var targets=ops.deviceSnapshot(body.path("deviceIds")).stream().map(row->Db.str(row,"id")).toList();
        var definition=Map.of("deviceIds",targets,"idleMinutes",OpsSupport.integer(body,"idleMinutes",5,240),
            "delayMinutes",OpsSupport.integer(body,"delayMinutes",1,60),"requireNoLesson",OpsSupport.bool(body,"requireNoLesson"),
            "respectCalendar",OpsSupport.bool(body,"respectCalendar"),"message",OpsSupport.text(body,"message",240));
        long now=Db.now();
        if(id==null) {
            if(ops.db.count("SELECT COUNT(*) FROM automation_rule WHERE school_id=?",ops.school.id())>=100)
                throw ApiException.invalid("规则数量已达上限");
            id=Db.id();
            ops.db.update("INSERT INTO automation_rule(id,school_id,name,enabled,definition,updated_by,updated_at) VALUES(?,?,?,?,?,?,?)",
                id,ops.school.id(),name,enabled,ops.json.write(definition),actor,now);
        } else {
            OpsSupport.revision(rule(id),body);
            ops.db.update("UPDATE automation_rule SET name=?,enabled=?,definition=?,revision=revision+1,updated_by=?,updated_at=? WHERE id=?",
                name,enabled,ops.json.write(definition),actor,now,id);
            ops.db.update("""
                UPDATE automation_run SET state='CANCELLED',reason='RULE_CHANGED',updated_at=?
                WHERE rule_id=? AND state IN ('REMINDING','WAITING')
                """,now,id);
            ops.db.update("UPDATE automation_run SET latched=FALSE WHERE rule_id=? AND latched=TRUE",id);
        }
        audit.record(actor,"AUTOMATION_RULE_SAVE",id,"SUCCESS");
        return Map.of("id",id);
    }
    public Object runs(int offset,int limit) {
        OpsSupport.page(offset,limit);
        return Map.of("items",ops.db.list("""
            SELECT a.*,r.name AS rule_name,d.name AS device_name,t.status AS action_status
            FROM automation_run a JOIN automation_rule r ON r.id=a.rule_id JOIN device d ON d.id=a.device_id
            LEFT JOIN command_target t ON t.task_id=a.action_task_id AND t.device_id=a.device_id
            WHERE r.school_id=? ORDER BY a.created_at DESC,a.id DESC LIMIT ? OFFSET ?
            """,ops.school.id(),limit,offset),"total",ops.db.count("""
            SELECT COUNT(*) FROM automation_run a JOIN automation_rule r ON r.id=a.rule_id WHERE r.school_id=?
            """,ops.school.id()));
    }
    @Transactional
    public Object cancel(String id,String actor) {
        requireWriter(actor);
        ops.lockSchool();
        var run=ops.db.one("""
            SELECT a.state FROM automation_run a JOIN automation_rule r ON r.id=a.rule_id
            WHERE a.id=? AND r.school_id=? FOR UPDATE
            """,id,ops.school.id());
        if(run==null) throw new ApiException(404,"E_NOT_FOUND","自动化记录不存在");
        if("CANCELLED".equals(run.get("state"))) return Map.of("cancelled",true);
        if(!ACTIVE.contains(Db.str(run,"state"))) throw new ApiException(409,"E_AUTOMATION_STATE","当前记录无法取消");
        finish(id,"CANCELLED","OPERATOR_CANCELLED",Db.now(),true);
        audit.record(actor,"AUTOMATION_CANCEL",id,"SUCCESS");
        return Map.of("cancelled",true);
    }
    public Object teacherRuns(String actor) {
        requireTeacher(actor);
        return ops.db.list("""
            SELECT ar.id,ar.state,ar.due_at,d.name AS device_name,p.name AS room_name
            FROM automation_run ar JOIN automation_rule r ON r.id=ar.rule_id
            JOIN device d ON d.id=ar.device_id JOIN device_asset da ON da.device_id=d.id
            JOIN campus_place p ON p.id=da.place_id
            WHERE r.school_id=? AND ar.state IN ('REMINDING','WAITING') AND
            """+TEACHER_ROOMS+" ORDER BY ar.created_at DESC,ar.id LIMIT 100",ops.school.id(),actor,Db.now());
    }
    @Transactional
    public Object teacherCancel(String id,String actor) {
        ops.lockSchool();
        requireTeacher(actor);
        var run=ops.db.one("""
            SELECT ar.state,ar.reason FROM automation_run ar JOIN automation_rule r ON r.id=ar.rule_id
            WHERE ar.id=? AND r.school_id=? AND
            """+TEACHER_ROOMS+" FOR UPDATE",id,ops.school.id(),actor,Db.now());
        if(run==null) throw new ApiException(404,"E_NOT_FOUND","自动化记录不存在");
        if("TEACHER_CANCELLED".equals(run.get("reason"))) return Map.of("cancelled",true);
        if(!ACTIVE.contains(Db.str(run,"state"))) throw new ApiException(409,"E_AUTOMATION_STATE","当前记录无法取消");
        finish(id,"CANCELLED","TEACHER_CANCELLED",Db.now(),true);
        audit.record(actor,"AUTOMATION_CANCEL",id,"TEACHER_CANCELLED");
        return Map.of("cancelled",true);
    }
    private void requireTeacher(String actor) {
        if(!"TEACHER".equals(ops.activeRole(actor))) throw ApiException.denied();
    }
    @Scheduled(fixedDelayString="${sp.automation-scan-ms:15000}")
    public void tick() {
        for(var row:ops.db.list("SELECT id FROM automation_rule WHERE school_id=? AND enabled=TRUE",ops.school.id())) {
            try { tx.executeWithoutResult(status->evaluate(Db.str(row,"id"),Db.now())); }
            catch(RuntimeException e) {
                LoggerFactory.getLogger(AutomationService.class).warn("Automation evaluation failed for {}",row.get("id"),e);
            }
        }
    }
    private void evaluate(String id,long now) {
        ops.lockSchool();
        var row=rule(id);
        if(!Boolean.TRUE.equals(row.get("enabled"))) return;
        var definition=ops.json.read(Db.str(row,"definition"));
        JsonNode lesson=definition.path("requireNoLesson").asBoolean()
            ? ops.json.mapper.valueToTree(timetables.resolve(null,null,"current")) : null;
        var exception=definition.path("respectCalendar").asBoolean()?calendar.on(LocalDate.now(ZoneId.of("Asia/Shanghai"))):null;
        String actor=Db.str(row,"updated_by");
        boolean activeActor=ops.db.count("""
            SELECT COUNT(*) FROM sys_user WHERE id=? AND school_id=? AND enabled=TRUE AND role IN ('ADMIN','OPERATOR')
            """,actor,ops.school.id())==1;
        for(var target:definition.path("deviceIds")) {
            String device=target.asText();
            var machine=ops.db.one("""
                SELECT d.online,d.last_seen_at,d.metrics,d.capabilities,a.place_id FROM device d
                LEFT JOIN device_asset a ON a.device_id=d.id WHERE d.id=? AND d.school_id=? FOR UPDATE
                """,device,ops.school.id());
            var run=ops.db.one("SELECT * FROM automation_run WHERE rule_id=? AND device_id=? AND latched=TRUE",id,device);
            String reason=activeActor?blocked(machine,definition,lesson,exception,now):"ACTOR_DISABLED";
            if(reason!=null) {
                if(run!=null && ACTIVE.contains(Db.str(run,"state")))
                    finish(Db.str(run,"id"),"CANCELLED",reason,now,false);
                else if(run!=null) ops.db.update("UPDATE automation_run SET latched=FALSE WHERE id=?",run.get("id"));
            } else if(run==null) {
                var payload=ops.json.mapper.valueToTree(Map.of("title","教室设备即将锁屏","body",definition.path("message").asText(),
                    "mode","normal","ttlSeconds",60));
                var task=commands.create(List.of(device),"SEND_MESSAGE",payload,now+90000,actor,null,null,true);
                ops.db.update("""
                    INSERT INTO automation_run(id,rule_id,device_id,state,reminder_id,created_at,updated_at)
                    VALUES(?,?,?,'REMINDING',?,?,?)
                    """,Db.id(),id,device,task.get("taskId"),now,now);
            } else advance(run,definition,device,actor,now);
        }
    }
    private String blocked(Map<String,Object> device,JsonNode definition,JsonNode lesson,Map<String,Object> exception,long now) {
        if(device==null || !Boolean.TRUE.equals(device.get("online")) || Db.num(device,"last_seen_at")<now-90000) return "OFFLINE";
        var idle=ops.json.read(Db.str(device,"metrics")).path("interactiveIdleSeconds");
        if(!idle.isIntegralNumber() || !idle.canConvertToLong() || idle.longValue()<definition.path("idleMinutes").asInt()*60L)
            return "IDLE_CONDITION_UNMET";
        var supported=new HashSet<String>();
        ops.json.read(Db.str(device,"capabilities")).forEach(value->supported.add(value.asText()));
        if(!supported.containsAll(Set.of("SEND_MESSAGE","LOCK_SCREEN"))) return "UNSUPPORTED";
        if(exception!=null && Set.of("HOLIDAY","EXAM","CUSTOM").contains(Db.str(exception,"type"))) return "CALENDAR_EXCEPTION";
        if(lesson!=null) {
            String room=Db.str(device,"place_id");
            boolean scheduled=false;
            for(var value:lesson.path("scheduledRooms")) if(room.equals(value.asText())) scheduled=true;
            if(room.isEmpty() || !scheduled) return "TIMETABLE_UNAVAILABLE";
            for(var item:lesson.path("items")) {
                if(!item.path("upcoming").asBoolean() && room.equals(item.path("lesson").path("roomId").asText())) return "LESSON_ACTIVE";
            }
        }
        return null;
    }
    private void advance(Map<String,Object> run,JsonNode definition,String device,String actor,long now) {
        String id=Db.str(run,"id");
        if("REMINDING".equals(run.get("state"))) {
            var target=ops.db.one("SELECT status FROM command_target WHERE task_id=? AND device_id=?",run.get("reminder_id"),device);
            String result=target==null?"FAILED":Db.str(target,"status");
            if("SUCCESS".equals(result)) ops.db.update("UPDATE automation_run SET state='WAITING',due_at=?,updated_at=? WHERE id=?",
                now+definition.path("delayMinutes").asInt()*60000L,now,id);
            else if(CommandService.terminal(result) || now-Db.num(run,"created_at")>180000) finish(id,"SKIPPED","REMINDER_FAILED",now,true);
        } else if("WAITING".equals(run.get("state")) && Db.num(run,"due_at")<=now) {
            if(now-Db.num(run,"due_at")>90000) {
                finish(id,"SKIPPED","ACTION_WINDOW_EXPIRED",now,true);
                return;
            }
            if(commands.hasClassroomMedia(device,now)) {
                finish(id,"SKIPPED","CLASSROOM_MEDIA_ACTIVE",now,false);
                return;
            }
            var task=commands.create(List.of(device),"LOCK_SCREEN",ops.json.read("{}"),now+30000,actor,null,null,true);
            ops.db.update("UPDATE automation_run SET state='SUBMITTED',action_task_id=?,updated_at=? WHERE id=?",task.get("taskId"),now,id);
        }
    }
    private void finish(String id,String state,String reason,long now,boolean latched) {
        ops.db.update("UPDATE automation_run SET state=?,reason=?,updated_at=?,latched=? WHERE id=?",state,reason,now,latched,id);
    }
    private Map<String,Object> rule(String id) {
        var row=ops.db.one("SELECT * FROM automation_rule WHERE id=? AND school_id=? FOR UPDATE",id,ops.school.id());
        if(row==null) throw new ApiException(404,"E_NOT_FOUND","自动化规则不存在");
        return row;
    }
    private void requireWriter(String actor) {
        if(!Set.of("ADMIN","OPERATOR").contains(ops.activeRole(actor))) throw ApiException.denied();
    }
}
