package io.github.classaegis.server.cloud;

import tools.jackson.databind.JsonNode;
import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.command.CommandPolicy;
import io.github.classaegis.server.common.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

@Service
public class CloudInbox {
    private final Db db; private final Json json; private final CommandService commands;
    private final io.github.classaegis.server.audit.AuditService audit;
    private final io.github.classaegis.server.command.DispatchSignal dispatch;
    public CloudInbox(Db db,Json json,CommandService commands,io.github.classaegis.server.audit.AuditService audit,io.github.classaegis.server.command.DispatchSignal dispatch) { this.db=db; this.json=json; this.commands=commands; this.audit=audit; this.dispatch=dispatch; }
    @Transactional public void ingest(JsonNode page) {
        var binding=db.one("SELECT * FROM cloud_binding WHERE id=1 FOR UPDATE");
        long cursor=Db.num(binding,"after_seq"), previous=cursor;
        if(!page.path("commands").isArray() || page.path("commands").size()>100 || !page.path("nextSeq").isIntegralNumber()) throw new CloudClient.Failure(502,"E_CLOUD_RESPONSE_INVALID",0);
        for(var c:page.path("commands")) {
            if(!c.path("seq").isIntegralNumber() || c.path("seq").longValue()<=previous) throw new CloudClient.Failure(502,"E_CLOUD_SEQUENCE",0);
            previous=c.path("seq").longValue();
            String commandId=c.path("commandId").asText();
            if(!uuid(commandId)) throw new CloudClient.Failure(502,"E_CLOUD_COMMAND_ID",0);
            var existing=db.one("SELECT * FROM cloud_inbox WHERE command_id=?",commandId);
            if(existing!=null) {
                if(Db.num(existing,"seq")!=previous || !json.read(Db.str(existing,"body")).equals(c)) throw new CloudClient.Failure(502,"E_CLOUD_COMMAND_CONFLICT",0);
                continue;
            }
            String reason=validate(c,binding); String targetId=null;
            if(reason==null) {
                var device=db.one("SELECT id FROM device WHERE sn=?",c.path("sn").asText());
                commands.create(List.of(Db.str(device,"id")),c.path("type").asText(),c.path("payload"),c.path("expiresAt").longValue(),"cloud:"+commandId,commandId,c.path("msgId").asText(),false);
                targetId=Db.str(db.one("SELECT id FROM command_target WHERE cloud_command_id=?",commandId),"id");
            }
            long now=Db.now();
            var ack=json.mapper.createObjectNode().put("commandId",commandId).put("seq",previous).put("status",reason==null?"ACCEPTED":"REJECTED").put("acceptedAt",now);
            if(reason!=null) ack.put("reason",reason);
            db.update("INSERT INTO cloud_inbox(command_id,seq,body,state,target_id,reason,ack_request_id,ack_body,created_at) VALUES(?,?,?,'RECEIVED',?,?,?,?,?)",commandId,previous,json.write(c),targetId,reason,Db.id(),json.write(ack),now);
            if(reason!=null) audit.record("cloud","COMMAND_REJECTED",commandId,reason);
        }
        long next=page.path("nextSeq").longValue();
        if(next!=previous) throw new CloudClient.Failure(502,"E_CLOUD_SEQUENCE",0);
        db.update("UPDATE cloud_binding SET after_seq=? WHERE id=1",next);
    }
    private String validate(JsonNode c,Map<String,Object> binding) {
        if("DIAGNOSTICS_COLLECT".equals(c.path("type").asText())) return "E_UNSUPPORTED_TYPE";
        if(!Db.str(binding,"school_id").equals(c.path("schoolId").asText())) return "E_SCOPE_DENIED";
        if(!c.path("expiresAt").isIntegralNumber() || c.path("expiresAt").longValue()<=Db.now()) return "E_COMMAND_EXPIRED";
        if(c.path("expiresAt").longValue()>Db.now()+86400000) return "E_INVALID_PAYLOAD";
        if(!uuid(c.path("msgId").asText())) return "E_INVALID_PAYLOAD";
        if(db.count("SELECT COUNT(*) FROM command_target WHERE msg_id=?",c.path("msgId").asText())>0) return "E_DUPLICATE";
        if(db.count("SELECT COUNT(*) FROM device WHERE sn=?",c.path("sn").asText())==0) return "E_DEVICE_NOT_FOUND";
        try { CommandPolicy.validate(c.path("type").asText(),c.path("payload")); }
        catch(ApiException e) { return e.code; }
        return null;
    }
    static boolean uuid(String value) { try { return java.util.UUID.fromString(value).toString().equals(value); } catch(Exception e) { return false; } }
    @Transactional public void confirmed(String commandId) {
        var inbox=db.one("SELECT * FROM cloud_inbox WHERE command_id=? FOR UPDATE",commandId);
        if(inbox==null || !Db.str(inbox,"state").equals("RECEIVED")) return;
        boolean accepted="ACCEPTED".equals(json.read(Db.str(inbox,"ack_body")).path("status").asText());
        db.update("UPDATE cloud_inbox SET state=?,accepted_at=? WHERE command_id=?",accepted?"ACCEPTED":"REJECTED",Db.now(),commandId);
        if(accepted && inbox.get("target_id")!=null) db.update("UPDATE command_target SET dispatch_allowed=TRUE WHERE id=?",inbox.get("target_id"));
        if(accepted) dispatch.afterCommit();
    }
}
