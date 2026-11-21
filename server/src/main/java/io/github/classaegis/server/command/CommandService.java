package io.github.classaegis.server.command;

import tools.jackson.databind.JsonNode;
import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.auth.SchoolContext;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.cloud.CloudOutbox;
import io.github.classaegis.server.cloud.CloudPrivacy;
import io.github.classaegis.server.common.*;
import io.github.classaegis.server.push.EventPush;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class CommandService {
    private final Db db; private final SchoolContext school; private final Secrets secrets; private final Json json;
    private final AuditService audit; private final CloudOutbox outbox; private final EventPush push; private final DispatchSignal dispatch;
    @org.springframework.beans.factory.annotation.Value("${sp.approvals.reboot-threshold:10}")
    private int rebootThreshold;
    private static final Set<String> POWER_AND_LOCK=Set.of("LOCK_SCREEN","REBOOT","SHUTDOWN");
    private static final Set<String> CLASSROOM_MEDIA=Set.of("PLAY_BELL","PLAY_LISTENING","SHOW_COUNTDOWN");
    public CommandService(Db db,SchoolContext school,Secrets secrets,Json json,AuditService audit,CloudOutbox outbox,EventPush push,DispatchSignal dispatch) {
        this.db=db; this.school=school; this.secrets=secrets; this.json=json; this.audit=audit; this.outbox=outbox; this.push=push; this.dispatch=dispatch;
    }
    @Transactional public Map<String,Object> create(List<String> deviceIds,String type,JsonNode payload,long expiresAt,String actor,String cloudId,String msgId,boolean allowed) {
        if("CACHE_RESOURCE".equals(type)) throw ApiException.denied();
        return createInternal(deviceIds,type,payload,expiresAt,actor,cloudId,msgId,allowed,false,false);
    }
    @Transactional public Map<String,Object> distributeResource(List<String> ids,JsonNode payload,long expiresAt,String actor) {
        return createInternal(ids,"CACHE_RESOURCE",payload,expiresAt,actor,null,null,true,false,false);
    }
    @Transactional public Map<String,Object> createExtension(List<String> deviceIds,String type,JsonNode payload,long expiresAt,String actor) {
        return createInternal(deviceIds,type,payload,expiresAt,actor,null,null,true,true,false);
    }

    @Transactional public Map<String,Object> createReviewedExtension(List<String> ids,String type,JsonNode payload,long expiresAt,String actor,String approvalId) {
        var row=reviewedApproval(approvalId,type,actor,ids);
        var parameters=json.read(Db.str(row,"parameters"));
        boolean matches=switch(type) {
            case "SOFTWARE_UNINSTALL" -> parameters.equals(payload);
            case "FEATURE_POLICY_APPLY" -> parameters.path("policyId").equals(payload.path("policyId"))
                && parameters.path("revision").asLong(-1)==payload.path("revision").asLong(-2);
            default -> false;
        };
        if(!matches) throw ApiException.denied();
        return recordApprovedTask(approvalId,createInternal(ids,type,payload,expiresAt,actor,null,null,true,true,true));
    }
    public int rebootThreshold() { return Math.clamp(rebootThreshold,1,100); }

    @Transactional public Map<String,Object> executeReviewedPower(String approvalId,String type,String actor,List<String> ids) {
        if(!Set.of("REBOOT","SHUTDOWN").contains(type)) throw ApiException.denied();
        reviewedApproval(approvalId,type,actor,ids);
        return recordApprovedTask(approvalId,createInternal(ids,type,json.read("{}"),Db.now()+600000,actor,null,null,true,false,true));
    }

    private Map<String,Object> reviewedApproval(String approvalId,String type,String actor,List<String> ids) {
        var approval=db.one("SELECT * FROM batch_approval WHERE id=? AND school_id=? FOR UPDATE",approvalId,school.id());
        if(approval==null || !"APPROVED".equals(Db.str(approval,"state"))
            || !type.equals(approval.get("action")) || !actor.equals(approval.get("requested_by"))
            || approval.get("task_id")!=null || Db.num(approval,"expires_at")<=Db.now())
            throw ApiException.denied();
        String reviewer=Db.str(approval,"reviewer_id");
        if(db.count("SELECT COUNT(*) FROM sys_user WHERE id=? AND school_id=? AND role='ADMIN' AND enabled=TRUE",reviewer,school.id())!=1
            || reviewer.equals(actor)) throw ApiException.denied();
        var approvedIds=new HashSet<String>();
        json.read(Db.str(approval,"device_snapshot")).forEach(device->approvedIds.add(device.path("id").asText()));
        if(!approvedIds.equals(new HashSet<>(ids))) throw ApiException.denied();
        return approval;
    }

    private Map<String,Object> recordApprovedTask(String approvalId,Map<String,Object> task) {
        db.update("UPDATE batch_approval SET task_id=? WHERE id=?",task.get("taskId"),approvalId);
        return task;
    }

    private Map<String,Object> createInternal(List<String> deviceIds,String type,JsonNode payload,long expiresAt,String actor,String cloudId,String msgId,boolean allowed,boolean extension,boolean reviewed) {
        long timeout=extension?io.github.classaegis.server.extensions.FeatureSchema.command(type,payload):CommandPolicy.validate(type,payload), now=Db.now();
        if(expiresAt<=now || expiresAt>now+86400000) throw new ApiException(400,"E_COMMAND_EXPIRED","expiresAt must be within next 24 hours");
        if(deviceIds==null || deviceIds.isEmpty() || deviceIds.size()>100 || new HashSet<>(deviceIds).size()!=deviceIds.size()) throw ApiException.invalid("1..100 unique deviceIds required");
        if((type.equals("SHUTDOWN") || Set.of("REBOOT","SOFTWARE_UNINSTALL","FEATURE_POLICY_APPLY").contains(type)
            && deviceIds.size()>=rebootThreshold()) && !reviewed)
            throw new ApiException(409,"E_APPROVAL_REQUIRED","此操作需要提交审批");
        if(cloudId!=null && (deviceIds.size()!=1 || msgId==null)) throw ApiException.invalid("invalid cloud target");
        String taskId=Db.id();
        db.update("INSERT INTO command_task(id,school_id,type,payload,origin,created_by,created_at,expires_at,execution_timeout_ms) VALUES(?,?,?,?,?,?,?,?,?)",taskId,school.id(),type,json.write(payload),cloudId==null?"LOCAL":"CLOUD",actor,now,expiresAt,timeout);
        var targets=new ArrayList<Map<String,Object>>();
        // 一致锁顺序避免批量下发的设备行锁互锁。
        for(String deviceId:deviceIds.stream().sorted().toList()) {
            var device=db.one("SELECT d.*,c.secret_cipher FROM device d JOIN device_credential c ON c.device_id=d.id WHERE d.id=? AND d.school_id=? FOR UPDATE",deviceId,school.id());
            if(device==null) throw new ApiException(404,"E_DEVICE_NOT_FOUND","device not found");
            if(allowed) checkClassroomConflict(deviceId,type,now);
            if(extension || Set.of("SHUTDOWN","PLAY_BELL","PLAY_LISTENING","SHOW_COUNTDOWN","CACHE_RESOURCE").contains(type)) {
                String capability=extension?io.github.classaegis.server.extensions.FeatureSchema.capability(type,payload.path("feature").asText()):
                    type.equals("PLAY_BELL") && payload.has("wav")?"PLAY_BELL_WAV":type;
                boolean supported=false;for(var c:json.read(Db.str(device,"capabilities")))if(c.isTextual() && c.asText().equals(capability)) supported=true;
                if(!supported) throw new ApiException(409,"E_CAPABILITY_NOT_SUPPORTED","设备 "+Db.str(device,"sn")+" 未声明支持 "+capability);
            }
            long seq=Db.num(device,"next_seq")+1; db.update("UPDATE device SET next_seq=? WHERE id=?",seq,deviceId);
            String targetId=Db.id(), messageId=msgId==null?Db.id():msgId;
            String raw=CommandProtocol.canonicalPayload(json.write(Set.of("PLAY_BELL","PLAY_LISTENING","SHOW_COUNTDOWN").contains(type)
                ? ((tools.jackson.databind.node.ObjectNode)payload.deepCopy()).put("expiresAt",expiresAt):payload));
            String sig=CommandProtocol.sign(secrets.decrypt(Db.str(device,"secret_cipher")),messageId,type,raw,now);
            // 不让 ObjectMapper 重写 payload 数值字面量；wire 在重试和双通道间保持一致。
            String wire="{\"msgId\":"+json.write(messageId)+",\"type\":"+json.write(type)+",\"payload\":"+raw+",\"ts\":"+now+",\"sig\":"+json.write(sig)+"}";
            db.update("INSERT INTO command_target(id,task_id,device_id,msg_id,seq,status,wire,cloud_command_id,dispatch_allowed,created_at) VALUES(?,?,?,?,?,'PENDING',?,?,?,?)",targetId,taskId,deviceId,messageId,seq,wire,cloudId,allowed,now);
            db.update("INSERT INTO command_delivery(target_id,next_attempt_at) VALUES(?,?)",targetId,now);
            targets.add(Map.of("id",targetId,"deviceId",deviceId,"msgId",messageId,"seq",seq));
        }
        audit.record(actor,"COMMAND_CREATE",taskId,"SUCCESS"); push.afterCommit("command-created",Map.of("taskId",taskId));
        if(allowed) dispatch.afterCommit();
        return Map.of("taskId",taskId,"targets",targets);
    }
    public List<Map<String,Object>> list(int limit) {
        return db.list("SELECT k.id,k.type,k.origin,k.created_by,k.created_at,k.expires_at,COUNT(t.id) AS target_count,"
                + "SUM(t.status='PENDING') AS pending_count,SUM(t.status='DELIVERED') AS delivered_count,"
                + "SUM(t.status='EXECUTING') AS executing_count,SUM(t.status='SUCCESS') AS success_count,"
                + "SUM(t.status='FAILED') AS failed_count,SUM(t.status='EXPIRED') AS expired_count,"
                + "CASE WHEN COUNT(t.id)=SUM(t.status='PENDING') THEN 'PENDING' WHEN COUNT(t.id)=SUM(t.status='DELIVERED') THEN 'DELIVERED' WHEN SUM(t.status IN ('PENDING','DELIVERED','EXECUTING'))>0 THEN 'EXECUTING' "
                + "WHEN SUM(t.status='FAILED')>0 THEN 'FAILED' WHEN SUM(t.status='EXPIRED')>0 THEN 'EXPIRED' ELSE 'SUCCESS' END AS status "
                + "FROM command_task k LEFT JOIN command_target t ON t.task_id=k.id WHERE k.school_id=? "
                + "GROUP BY k.id,k.type,k.origin,k.created_by,k.created_at,k.expires_at ORDER BY k.created_at DESC,k.id DESC LIMIT ?",
                school.id(),Math.max(1,Math.min(100,limit)));
    }
    public Map<String,Object> detail(String taskId) {
        var task=db.one("SELECT * FROM command_task WHERE id=? AND school_id=?",taskId,school.id());
        if(task==null) throw new ApiException(404,"E_NOT_FOUND","task not found");
        return Map.of("task",task,"targets",db.list("SELECT id,device_id,msg_id,seq,status,delivered_at,executing_at,finished_at,result,error FROM command_target WHERE task_id=?",taskId),"receipts",db.list("SELECT r.* FROM command_receipt r JOIN command_target t ON r.target_id=t.id WHERE t.task_id=? ORDER BY r.received_at,r.id",taskId));
    }
    private void checkClassroomConflict(String device,String type,long now) {
        if(!POWER_AND_LOCK.contains(type) && !CLASSROOM_MEDIA.contains(type)) return;
        var blocking=classroomConflict(device,CLASSROOM_MEDIA.contains(type),now);
        if(blocking!=null) throw new ApiException(409,"E_CLASSROOM_COMMAND_CONFLICT","该设备已有冲突指令 "+Db.str(blocking,"type"));
    }
    public boolean hasClassroomMedia(String device,long now) {
        return classroomConflict(device,false,now)!=null;
    }
    private Map<String,Object> classroomConflict(String device,boolean media,long now) {
        return db.one("""
            SELECT t.type FROM command_target c JOIN command_task t ON t.id=c.task_id
            WHERE c.device_id=? AND c.dispatch_allowed=TRUE AND c.status IN ('PENDING','DELIVERED','EXECUTING')
            AND t.type IN ('LOCK_SCREEN','REBOOT','SHUTDOWN','PLAY_BELL','PLAY_LISTENING','SHOW_COUNTDOWN')
            AND (t.type IN ('PLAY_BELL','PLAY_LISTENING','SHOW_COUNTDOWN'))<>?
            AND COALESCE(c.executing_at+t.execution_timeout_ms,t.expires_at)>?
            LIMIT 1 FOR UPDATE OF c
            """,device,media,now);
    }
    @Transactional public Map<String,Object> retry(String taskId,String actor) {
        var task=db.one("SELECT * FROM command_task WHERE id=? AND school_id=?",taskId,school.id());
        if(task==null) throw new ApiException(404,"E_NOT_FOUND","task not found");
        if("CACHE_RESOURCE".equals(task.get("type"))) throw new ApiException(409,"E_USE_RESOURCE_CACHE","请在资源缓存页面重新分发");
        if(db.count("SELECT COUNT(*) FROM campus_notification WHERE task_id=?",taskId)>0) throw new ApiException(409,"E_USE_NOTIFICATION_API","create a new notification with a new requestId to resend");
        var targets=db.list("SELECT device_id FROM command_target WHERE task_id=? AND status IN ('FAILED','EXPIRED')",taskId);
        if(targets.isEmpty()) throw ApiException.invalid("no failed or expired targets");
        return create(targets.stream().map(t->Db.str(t,"device_id")).toList(),Db.str(task,"type"),json.read(Db.str(task,"payload")),Db.now()+600000,actor,null,null,true);
    }
    @Transactional public Map<String,Object> pending(String deviceId,long after,int limit) {
        if(after<0 || limit<1 || limit>100) throw ApiException.invalid("invalid pagination");
        var rows=db.list("SELECT c.* FROM command_target c JOIN command_task t ON t.id=c.task_id WHERE c.device_id=? AND c.seq>? AND c.dispatch_allowed=TRUE AND c.status IN ('PENDING','DELIVERED') AND t.expires_at>? ORDER BY c.seq LIMIT ?",deviceId,after,Db.now(),limit);
        var commands=rows.stream().map(row->Map.of("seq",Db.num(row,"seq"),"command",json.read(Db.str(row,"wire")))).toList();
        long next=rows.isEmpty()?after:Db.num(rows.get(rows.size()-1),"seq");
        long count=db.count("SELECT COUNT(*) FROM command_target c JOIN command_task t ON t.id=c.task_id WHERE c.device_id=? AND c.seq>? AND c.dispatch_allowed=TRUE AND c.status IN ('PENDING','DELIVERED') AND t.expires_at>?",deviceId,next,Db.now());
        return Map.of("commands",commands,"nextSeq",next,"pendingCount",count);
    }
    public static boolean terminal(String status) { return Set.of("SUCCESS","FAILED","EXPIRED").contains(status); }
    @Transactional public void receipt(String sn,JsonNode body) {
        String msgId=body.path("msgId").asText(), status=body.path("status").asText();
        if(!Set.of("EXECUTING","PROGRESS","SUCCESS","FAILED","OFFLINE").contains(status) || !body.path("ts").canConvertToLong()) throw ApiException.invalid("invalid receipt");
        var target=db.one("SELECT c.* FROM command_target c JOIN device d ON d.id=c.device_id WHERE c.msg_id=? AND d.sn=? AND d.school_id=? FOR UPDATE",msgId,sn,school.id());
        if(target==null || !Boolean.TRUE.equals(target.get("dispatch_allowed"))) throw ApiException.denied();
        String raw=json.write(body), id=Db.str(target,"id"), hash=Secrets.hash(id+"\n"+CommandProtocol.canonicalPayload(raw));
        if(db.count("SELECT COUNT(*) FROM command_receipt WHERE event_hash=?",hash)>0) return;
        long now=Db.now();
        db.update("INSERT INTO command_receipt(id,target_id,event_hash,status,body,business_ts,received_at) VALUES(?,?,?,?,?,?,?)",Db.id(),id,hash,status,raw,body.path("ts").longValue(),now);
        boolean changed=!terminal(Db.str(target,"status")) && !status.equals("OFFLINE");
        if(changed) {
            String state=status.equals("PROGRESS")?"EXECUTING":status;
            db.update("UPDATE command_target SET status=?,executing_at=COALESCE(executing_at,?),finished_at=?,result=?,error=? WHERE id=?",state,now,terminal(state)?now:null,json.write(body.path("result")),json.write(body.path("error")),id);
        }
        audit.record(Db.str(target,"device_id"),"COMMAND_RECEIPT",id,changed?status:"HISTORY_ONLY");
        // 迟到事件只留校，避免云端终态被迟到 PROGRESS 覆盖。
        if((changed || status.equals("OFFLINE") && !terminal(Db.str(target,"status"))) && target.get("cloud_command_id")!=null) result(target,sn,status,body.path("result"),body.path("error"),body.path("ts").longValue());
        push.afterCommit("command-result",Map.of("taskId",Db.str(target,"task_id"),"targetId",id,"status",changed?status:Db.str(target,"status")));
    }
    public void result(Map<String,Object> target,String sn,String status,JsonNode result,JsonNode error,long ts) {
        Map<String,Object> item=new LinkedHashMap<>(); item.put("commandId",Db.str(target,"cloud_command_id")); item.put("msgId",Db.str(target,"msg_id")); item.put("sn",sn); item.put("status",status);
        item.put("result",CloudPrivacy.result(result)); item.put("error",CloudPrivacy.error(error)); item.put("ts",ts);
        outbox.enqueue("command-results:batch",List.of(item));
    }
    @Transactional public void expire(String targetId) {
        var target=db.one("SELECT c.*,t.expires_at,t.execution_timeout_ms,d.sn FROM command_target c JOIN command_task t ON t.id=c.task_id JOIN device d ON d.id=c.device_id WHERE c.id=? FOR UPDATE",targetId);
        if(target==null || terminal(Db.str(target,"status")) || !Boolean.TRUE.equals(target.get("dispatch_allowed"))) return;
        boolean claimed=target.get("executing_at")!=null;
        long deadline=claimed?Db.num(target,"executing_at")+Db.num(target,"execution_timeout_ms"):Db.num(target,"expires_at");
        if(Db.now()<deadline) return;
        long now=Db.now(); String status=claimed?"FAILED":"EXPIRED";
        JsonNode error=json.read(json.write(Map.of("code",claimed?"E_TIMEOUT":"E_COMMAND_EXPIRED")));
        db.update("UPDATE command_target SET status=?,finished_at=?,error=? WHERE id=?",status,now,json.write(error),targetId);
        audit.record("system","COMMAND_TIMEOUT",targetId,status);
        if(target.get("cloud_command_id")!=null) result(target,Db.str(target,"sn"),"FAILED",null,error,now);
        push.afterCommit("command-result",Map.of("taskId",Db.str(target,"task_id"),"targetId",targetId,"status",status));
    }
}
