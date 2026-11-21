package io.github.classaegis.server.operations;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.command.CommandProtocol;
import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.extensions.FeaturePolicyService;
import io.github.classaegis.server.extensions.FeatureSchema;
import io.github.classaegis.server.common.ApiException;
import io.github.classaegis.server.common.Db;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.util.Map;
import java.util.Set;
import java.util.ArrayList;

@Service
public class BatchApprovalService {
    private final OpsSupport ops;
    private final CommandService commands;
    private final AuditService audit;
    private final FeaturePolicyService policies;

    public BatchApprovalService(OpsSupport ops,CommandService commands,AuditService audit,FeaturePolicyService policies) {
        this.ops=ops;
        this.commands=commands;
        this.audit=audit;
        this.policies=policies;
    }

    public Object list(int offset,int limit,String actor) {
        String role=ops.activeRole(actor);
        OpsSupport.page(offset,limit);
        var rows=ops.db.list("""
            SELECT b.*,u.display_name AS requester,r.display_name AS reviewer
            FROM batch_approval b JOIN sys_user u ON u.id=b.requested_by LEFT JOIN sys_user r ON r.id=b.reviewer_id
            WHERE b.school_id=? AND (? OR b.requested_by=?) ORDER BY b.requested_at DESC,b.id DESC LIMIT ? OFFSET ?
            """,ops.school.id(),!"OPERATOR".equals(role),actor,limit,offset);
        return Map.of("threshold",commands.rebootThreshold(),"items",rows.stream().map(row->view(row,actor,role)).toList());
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Object request(JsonNode body,String actor) {
        String role=ops.activeRole(actor);
        if(!Set.of("ADMIN","OPERATOR").contains(role)) throw ApiException.denied();
        String key=OpsSupport.requestId(OpsSupport.text(body,"requestId",36));
        String reason=OpsSupport.text(body,"reason",500);
        int hours=OpsSupport.integer(body,"expiresHours",1,24);
        String hash=Secrets.hash(CommandProtocol.canonicalPayload(ops.json.write(body)));
        String school=ops.school.id();
        ops.lockSchool();
        var previous=ops.db.one("SELECT id,request_hash FROM batch_approval WHERE school_id=? AND requested_by=? AND request_id=? FOR UPDATE",school,actor,key);
        if(previous!=null) {
            if(!hash.equals(Db.str(previous,"request_hash"))) throw new ApiException(409,"E_REQUEST_CONFLICT","申请标识已用于不同内容");
            return view(require(Db.str(previous,"id")),actor,role);
        }
        String action=body.has("action")?OpsSupport.text(body,"action",32):"REBOOT";
        var params=ops.json.read("{}");
        var deviceIds=body.path("deviceIds");
        switch(action) {
            case "REBOOT","SHUTDOWN" -> { }
            case "SOFTWARE_UNINSTALL" -> {
                params=body.path("parameters");
                FeatureSchema.command(action,params);
            }
            case "FEATURE_POLICY_APPLY" -> {
                String policyId=OpsSupport.requestId(OpsSupport.text(body.path("parameters"),"policyId",36));
                var policy=ops.db.one("SELECT revision,device_ids FROM feature_policy WHERE id=? AND school_id=? FOR UPDATE",policyId,school);
                if(policy==null) throw missing();
                OpsSupport.revision(policy,body.path("parameters"));
                params=ops.json.mapper.valueToTree(Map.of("policyId",policyId,"revision",Db.num(policy,"revision")));
                deviceIds=ops.json.read(Db.str(policy,"device_ids"));
            }
            default -> throw ApiException.invalid("审批动作无效");
        }
        var devices=ops.deviceSnapshot(deviceIds);
        String id=Db.id();
        long now=Db.now();
        ops.db.update("""
            INSERT INTO batch_approval(id,school_id,requested_by,request_id,request_hash,device_snapshot,reason,requested_at,expires_at,state,action,parameters)
            VALUES (?,?,?,?,?,?,?,?,?,'PENDING',?,?)
            """,id,school,actor,key,hash,ops.json.write(devices),reason,now,now+hours*3600000L,action,ops.json.write(params));
        audit.record(actor,"BATCH_APPROVAL_REQUEST",id,"SUCCESS");
        return view(require(id),actor,role);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Object review(String id,JsonNode body,String actor) {
        String role=ops.activeRole(actor);
        if(!"ADMIN".equals(role)) throw ApiException.denied();
        String state=OpsSupport.text(body,"state",10);
        String note=OpsSupport.text(body,"note",500);
        if(!Set.of("APPROVED","REJECTED").contains(state)) throw ApiException.invalid("复核决定无效");
        ops.lockSchool();
        var row=ops.db.one("SELECT * FROM batch_approval WHERE id=? AND school_id=? FOR UPDATE",id,ops.school.id());
        if(row==null) throw missing();
        if(actor.equals(Db.str(row,"requested_by"))) throw ApiException.denied();
        if(state.equals(row.get("state")) && actor.equals(row.get("reviewer_id")) && note.equals(row.get("review_note")))
            return view(require(id),actor,role);
        long now=Db.now();
        if(!"PENDING".equals(row.get("state")) || Db.num(row,"expires_at")<=now)
            throw new ApiException(409,"E_APPROVAL_CLOSED","申请已处理或到期");
        if("APPROVED".equals(state) && !Set.of("ADMIN","OPERATOR").contains(ops.activeRole(Db.str(row,"requested_by"))))
            throw ApiException.denied();
        ops.db.update("UPDATE batch_approval SET state=?,reviewer_id=?,review_note=?,reviewed_at=? WHERE id=?",state,actor,note,now,id);
        if("APPROVED".equals(state)) execute(row);
        audit.record(actor,"BATCH_APPROVAL_REVIEW",id,state);
        return view(require(id),actor,role);
    }

    private void execute(Map<String,Object> row) {
        String action=Db.str(row,"action"), id=Db.str(row,"id"), requester=Db.str(row,"requested_by");
        var ids=new ArrayList<String>();
        ops.json.read(Db.str(row,"device_snapshot")).forEach(device->ids.add(device.path("id").asText()));
        switch(action) {
            case "REBOOT","SHUTDOWN" -> commands.executeReviewedPower(id,action,requester,ids);
            case "SOFTWARE_UNINSTALL" -> policies.actionReviewed(ops.json.mapper.valueToTree(Map.of(
                "action",action,"requestId",id,"deviceIds",ids,"parameters",ops.json.read(Db.str(row,"parameters")))),requester,id);
            case "FEATURE_POLICY_APPLY" -> {
                var parameters=ops.json.read(Db.str(row,"parameters"));
                policies.applyReviewed(parameters.path("policyId").asText(),ops.json.mapper.valueToTree(Map.of(
                    "requestId",id,"revision",parameters.path("revision").asLong())),requester,id);
            }
            default -> throw ApiException.denied();
        }
    }

    private Map<String,Object> require(String id) {
        var row=ops.db.one("""
            SELECT b.*,u.display_name AS requester,r.display_name AS reviewer FROM batch_approval b
            JOIN sys_user u ON u.id=b.requested_by LEFT JOIN sys_user r ON r.id=b.reviewer_id
            WHERE b.school_id=? AND b.id=?
            """,ops.school.id(),id);
        if(row==null) throw missing();
        return row;
    }

    private Object view(Map<String,Object> row,String actor,String role) {
        row.put("devices",ops.json.read(Db.str(row,"device_snapshot")));
        row.put("parameters",row.get("parameters")==null?ops.json.read("{}"):ops.json.read(Db.str(row,"parameters")));
        row.remove("device_snapshot");
        row.remove("request_hash");
        row.remove("request_id");
        if("PENDING".equals(row.get("state")) && Db.num(row,"expires_at")<=Db.now()) row.put("state","EXPIRED");
        row.put("canReview","ADMIN".equals(role) && "PENDING".equals(row.get("state")) && !actor.equals(row.get("requested_by")));
        return row;
    }

    private static ApiException missing() { return new ApiException(404,"E_NOT_FOUND","审批申请不存在"); }
}
