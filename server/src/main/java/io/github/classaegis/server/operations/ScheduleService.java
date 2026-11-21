package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.audit.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import java.util.*;

@Service
public class ScheduleService {
    private final OpsSupport o; private final CommandService commands; private final AuditService audit; private final TransactionTemplate tx;
    private final SchoolCalendar calendar;
    private final PreflightService preflight;
    private final ListeningAudio audio;
    public ScheduleService(OpsSupport o,CommandService commands,AuditService audit,TransactionTemplate tx,SchoolCalendar calendar,PreflightService preflight,ListeningAudio audio) { this.o=o; this.commands=commands; this.audit=audit; this.tx=tx; this.calendar=calendar; this.preflight=preflight; this.audio=audio; }
    public Object list() { return o.db.list("SELECT * FROM control_schedule WHERE school_id=? ORDER BY updated_at DESC,id DESC LIMIT 200",o.school.id()).stream().map(this::view).toList(); }
    private Object view(Map<String,Object> row) { var copy=new LinkedHashMap<>(row); copy.put("definition",o.json.read(Db.str(row,"definition"))); return copy; }
    private void devices(JsonNode definition) {
        var payload=definition.path("payload");
        if("PLAY_LISTENING".equals(definition.path("type").asText()) &&
            !audio.digest(payload.path("assetId").asText()).equals(payload.path("sha256").asText())) throw ApiException.invalid("听力素材摘要不匹配");
        for(var id:definition.path("deviceIds")) if(o.db.count("SELECT COUNT(*) FROM device WHERE school_id=? AND id=?",o.school.id(),id.asText())==0) throw new ApiException(404,"E_DEVICE_NOT_FOUND","计划关联设备不存在");
    }
    public Object preview(JsonNode b) {
        var d=b.path("definition"); SchedulePolicy.validate(d); devices(d); long time=Db.now(); List<Long> next=new ArrayList<>();
        var dates=calendar.scheduleDates();
        for(int i=0;i<5;i++) { Long n=SchedulePolicy.next(d,time,dates); if(n==null) break; next.add(n); time=n; }
        return Map.of("nextRuns",next,"catchUp",timedMedia(d)?"SKIP_AFTER_30_SECONDS":"SKIP_AFTER_5_MINUTES","deviceCount",d.path("deviceIds").size());
    }
    @Transactional public Object save(String id,JsonNode b,String actor) {
        o.lockSchool(); if(id==null && o.db.count("SELECT COUNT(*) FROM control_schedule WHERE school_id=?",o.school.id())>=200) throw ApiException.invalid("最多200个计划");
        var old=id==null?null:o.row("control_schedule",id,true); if(old!=null) OpsSupport.revision(old,b);
        String name=OpsSupport.text(b,"name",80); boolean enabled=OpsSupport.bool(b,"enabled"); var d=b.path("definition"); SchedulePolicy.validate(d); devices(d);
        if(enabled && "REBOOT".equals(d.path("type").asText()) && d.path("deviceIds").size()>=commands.rebootThreshold())
            throw new ApiException(409,"E_APPROVAL_REQUIRED","批量重启须从批量审批发起");
        long now=Db.now();
        Long next=enabled?SchedulePolicy.next(d,now,calendar.scheduleDates()):null;
        if(enabled && next==null && SchedulePolicy.next(d,now)==null) throw ApiException.invalid("有效期内没有后续执行时间");
        if(id==null) { id=Db.id(); o.db.update("INSERT INTO control_schedule(id,school_id,name,definition,enabled,next_run_at,created_by,updated_at) VALUES(?,?,?,?,?,?,?,?)",id,o.school.id(),name,o.json.write(d),enabled,next,actor,Db.now()); }
        else o.db.update("UPDATE control_schedule SET name=?,definition=?,enabled=?,next_run_at=?,revision=revision+1,updated_at=? WHERE id=?",name,o.json.write(d),enabled,next,Db.now(),id);
        audit.record(actor,"SCHEDULE_SAVE",id,"SUCCESS"); return view(o.row("control_schedule",id,false));
    }
    public Object runs(String id,int offset,int limit) {
        o.row("control_schedule",id,false); OpsSupport.page(offset,limit);
        return o.db.list("SELECT r.*, (SELECT COUNT(*) FROM command_target t WHERE t.task_id=r.task_id AND t.status='SUCCESS') AS success_count,(SELECT COUNT(*) FROM command_target t WHERE t.task_id=r.task_id AND t.status IN ('FAILED','EXPIRED')) AS failed_count,(SELECT COUNT(*) FROM command_target t WHERE t.task_id=r.task_id) AS target_count FROM control_schedule_run r WHERE r.schedule_id=? ORDER BY r.started_at DESC,r.id DESC LIMIT ? OFFSET ?",id,limit,offset);
    }
    @Transactional public Object manual(String id,String requestId,String actor) {
        o.lockSchool();
        String key="manual:"+OpsSupport.requestId(requestId); var row=o.row("control_schedule",id,true);
        var prior=o.db.one("SELECT * FROM control_schedule_run WHERE schedule_id=? AND occurrence_key=?",id,key); if(prior!=null) return prior;
        return createRun(row,key,Db.now(),"MANUAL",actor,false);
    }
    private Object createRun(Map<String,Object> row,String key,long at,String source,String actor,boolean skip) {
        String runId=Db.id(),id=Db.str(row,"id"); var d=o.json.read(Db.str(row,"definition"));
        String task=null,check=null,state=skip?"SKIPPED":"CREATED";
        if(!skip) {
            if("PREFLIGHT".equals(d.path("type").asText())) {
                var body=(tools.jackson.databind.node.ObjectNode)d.path("payload").deepCopy();
                body.set("deviceIds",d.path("deviceIds"));
                body.put("requestId",UUID.nameUUIDFromBytes((id+":"+key).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString());
                check=preflight.start(body,source.equals("AUTO")?Db.str(row,"created_by"):actor).get("id").toString();
            } else {
                List<String> ids=new ArrayList<>(); d.path("deviceIds").forEach(n->ids.add(n.asText()));
                boolean bell=timedMedia(d);
                long expires=bell?at+30000:Db.now()+d.path("validSeconds").longValue()*1000;
                task=commands.create(ids,d.path("type").asText(),d.path("payload"),expires,actor,null,null,true).get("taskId").toString();
            }
        }
        o.db.update("INSERT INTO control_schedule_run(id,schedule_id,occurrence_key,scheduled_at,started_at,source,state,task_id,preflight_run_id,error_code,snapshot) VALUES(?,?,?,?,?,?,?,?,?,?,?)",runId,id,key,at,Db.now(),source,state,task,check,skip?"E_MISFIRE_SKIPPED":null,Db.str(row,"definition"));
        audit.record(actor,"SCHEDULE_RUN",runId,state);
        return o.db.one("SELECT * FROM control_schedule_run WHERE id=?",runId);
    }
    public void runDue(String id) {
        try {
            tx.executeWithoutResult(s->{
                o.lockSchool();
                var row=o.row("control_schedule",id,true); long now=Db.now();
                if(!Boolean.TRUE.equals(row.get("enabled")) || row.get("next_run_at")==null || Db.num(row,"next_run_at")>now) return;
                long due=Db.num(row,"next_run_at"); String key="auto:"+due;
                boolean bell=timedMedia(o.json.read(Db.str(row,"definition")));
                if(o.db.count("SELECT COUNT(*) FROM control_schedule_run WHERE schedule_id=? AND occurrence_key=?",id,key)==0) createRun(row,key,due,"AUTO","scheduler",now-due>=(bell?30000:300000));
                advance(row,now);
            });
        } catch(ApiException failure) {
            // 创建任务失败回滚后单独持久化拒绝结果，防止每次扫描重复创建任务。
            tx.executeWithoutResult(s->{
                o.lockSchool();
                var row=o.row("control_schedule",id,true); long now=Db.now();
                if(!Boolean.TRUE.equals(row.get("enabled")) || row.get("next_run_at")==null || Db.num(row,"next_run_at")>now) return;
                long due=Db.num(row,"next_run_at");
                o.db.update("INSERT IGNORE INTO control_schedule_run(id,schedule_id,occurrence_key,scheduled_at,started_at,source,state,error_code,snapshot) VALUES(?,?,?,?,?,'AUTO','FAILED',?,?)",Db.id(),id,"auto:"+due,due,now,failure.code,Db.str(row,"definition"));
                advance(row,now); audit.record("scheduler","SCHEDULE_REJECTED",id,failure.code);
            });
        }
    }
    private static boolean timedMedia(JsonNode definition) {
        return Set.of("PLAY_BELL","PLAY_LISTENING").contains(definition.path("type").asText());
    }
    private void advance(Map<String,Object> row,long now) {
        var definition=o.json.read(Db.str(row,"definition"));
        Long next=SchedulePolicy.next(definition,now,calendar.scheduleDates());
        o.db.update("UPDATE control_schedule SET next_run_at=?,enabled=? WHERE id=?",next,next!=null || SchedulePolicy.next(definition,now)!=null,Db.str(row,"id"));
    }
}
