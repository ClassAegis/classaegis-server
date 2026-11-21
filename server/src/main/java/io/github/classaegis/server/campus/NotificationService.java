package io.github.classaegis.server.campus;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.auth.SchoolContext;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.command.CommandProtocol;
import io.github.classaegis.server.common.*;
import io.github.classaegis.server.push.EventPush;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.util.*;

@Service
public class NotificationService {
    private final Db db; private final Json json; private final SchoolContext school; private final CommandService commands;
    private final AuditService audit; private final EventPush push; private final ConfigurationService configurations;
    public NotificationService(Db db,Json json,SchoolContext school,CommandService commands,AuditService audit,EventPush push,ConfigurationService configurations) {
        this.db=db; this.json=json; this.school=school; this.commands=commands; this.audit=audit; this.push=push; this.configurations=configurations;
    }
    private void content(JsonNode body) {
        CampusValidation.text(body,"title",120); CampusValidation.text(body,"body",4000);
        if(!Set.of("NORMAL","IMPORTANT","URGENT").contains(body.path("priority").asText())) throw ApiException.invalid("invalid priority");
        if(!ConfigurationPolicy.MODES.contains(body.path("mode").asText())) throw ApiException.invalid("invalid mode");
        CampusValidation.number(body,"ttlSeconds",1,300);
    }
    @Transactional public Object create(JsonNode body,String actor) {
        CampusValidation.object(body,"requestId","deviceIds","title","body","priority","mode","ttlSeconds","expiresAt","confirmQuietHours");
        String requestId=CampusValidation.uuid(body,"requestId"); var ids=CampusValidation.devices(body); content(body);
        long expires=CampusValidation.number(body,"expiresAt",1,Long.MAX_VALUE);
        boolean override=CampusValidation.bool(body,"confirmQuietHours",false);
        String hash=Secrets.hash(CommandProtocol.canonicalPayload(json.write(body)));
        // 与配置修改采用同样的设备锁顺序；重复创建在这些锁之后查询。
        for(String id:ids) configurations.lockDevice(id);
        var existing=db.one("SELECT id,request_hash FROM campus_notification WHERE school_id=? AND request_id=? FOR UPDATE",school.id(),requestId);
        if(existing!=null) {
            if(!hash.equals(Db.str(existing,"request_hash"))) throw CampusValidation.conflict("requestId reused with different content");
            return detail(Db.str(existing,"id"));
        }
        long now=Db.now(); if(expires<=now || expires>now+86400000) throw ApiException.invalid("expiresAt must be within next 24 hours");
        for(String id:ids) {
            var device=db.one("SELECT capabilities FROM device WHERE id=?",id);
            var caps=json.read(Db.str(device,"capabilities")); boolean supports=false;
            for(var cap:caps) if("SEND_MESSAGE".equals(cap.asText())) supports=true;
            if(!supports) throw new ApiException(409,"E_CAPABILITY_REQUIRED","device has not advertised SEND_MESSAGE: "+id);
            if(!override && ConfigurationPolicy.quiet(json.read(Db.str(configurations.row(id),"desired")),now)) throw new ApiException(409,"E_QUIET_HOURS","notification requires confirmation during quiet hours");
        }
        String id=Db.id();
        var payload=json.read(json.write(Map.of("title",body.path("title").asText(),"body",body.path("body").asText(),"mode",body.path("mode").asText(),"ttlSeconds",body.path("ttlSeconds").intValue(),"priority",body.path("priority").asText(),"expiresAt",expires,"notificationId",id,"quietOverride",override)));
        var task=commands.create(ids,"SEND_MESSAGE",payload,expires,actor,null,null,true);
        db.update("INSERT INTO campus_notification(id,school_id,request_id,request_hash,task_id,title,body,priority,mode,ttl_seconds,expires_at,quiet_override,created_by,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",id,school.id(),requestId,hash,task.get("taskId"),body.path("title").asText(),body.path("body").asText(),body.path("priority").asText(),body.path("mode").asText(),body.path("ttlSeconds").intValue(),expires,override,actor,now);
        db.update("INSERT INTO notification_delivery(target_id,notification_id) SELECT id,? FROM command_target WHERE task_id=?",id,task.get("taskId"));
        audit.record(actor,"NOTIFICATION_CREATE",id,"SUCCESS"); return detail(id);
    }
    public Object list(int offset,int limit) {
        CampusValidation.page(offset,limit);
        return db.list("SELECT n.id,n.title,n.priority,n.mode,n.expires_at,n.created_at,n.task_id,COUNT(d.target_id) target_count,SUM(d.state='ACKNOWLEDGED') acknowledged_count FROM campus_notification n JOIN notification_delivery d ON d.notification_id=n.id WHERE n.school_id=? GROUP BY n.id,n.title,n.priority,n.mode,n.expires_at,n.created_at,n.task_id ORDER BY n.created_at DESC,n.id DESC LIMIT ? OFFSET ?",school.id(),limit,offset);
    }
    public Object detail(String id) {
        var row=db.one("SELECT * FROM campus_notification WHERE id=? AND school_id=?",id,school.id()); if(row==null) throw CampusValidation.missing("notification");
        return Map.of("notification",row,"deliveries",db.list("SELECT d.*,t.device_id,t.msg_id,t.status command_status,t.error,dv.name,dv.sn FROM notification_delivery d JOIN command_target t ON t.id=d.target_id JOIN device dv ON dv.id=t.device_id WHERE d.notification_id=? ORDER BY dv.sn",id),"events",db.list("SELECT e.* FROM notification_event e JOIN notification_delivery d ON d.target_id=e.target_id WHERE d.notification_id=? ORDER BY e.received_at,e.event_id",id));
    }
    @Transactional public Object events(String deviceId,JsonNode body) {
        CampusValidation.object(body,"events"); var events=body.path("events");
        if(!events.isArray() || events.isEmpty() || events.size()>100) throw ApiException.invalid("1..100 events required");
        // 锁设备串行化事件批次，任意无效项导致整个批次回滚。
        configurations.lockDevice(deviceId); var accepted=new ArrayList<String>();
        for(var event:events) {
            CampusValidation.object(event,"eventId","msgId","state","ts");
            String eventId=CampusValidation.uuid(event,"eventId"),msgId=CampusValidation.uuid(event,"msgId"),state=CampusValidation.text(event,"state",16);
            if(!Set.of("RECEIVED","SUBMITTED","DISPLAYED","ACKNOWLEDGED","DISMISSED","EXPIRED","CLOSED","FAILED").contains(state)) throw ApiException.invalid("invalid notification state");
            long ts=CampusValidation.number(event,"ts",1,Db.now()+300000);
            var delivery=db.one("SELECT d.* FROM notification_delivery d JOIN command_target t ON t.id=d.target_id WHERE t.msg_id=? AND t.device_id=? FOR UPDATE",msgId,deviceId);
            if(delivery==null) throw CampusValidation.missing("notification target");
            String hash=Secrets.hash(CommandProtocol.canonicalPayload(json.write(event)));
            var old=db.one("SELECT event_hash FROM notification_event WHERE device_id=? AND event_id=?",deviceId,eventId);
            if(old!=null) { if(!hash.equals(Db.str(old,"event_hash"))) throw CampusValidation.conflict("eventId reused"); accepted.add(eventId); continue; }
            db.update("INSERT INTO notification_event(device_id,event_id,target_id,state,business_ts,received_at,event_hash) VALUES(?,?,?,?,?,?,?)",deviceId,eventId,delivery.get("target_id"),state,ts,Db.now(),hash);
            String current=Db.str(delivery,"state");
            boolean terminal=Set.of("ACKNOWLEDGED","DISMISSED","EXPIRED","CLOSED","FAILED").contains(current);
            if(!terminal && (rank(state)>rank(current) || rank(state)==rank(current) && ts>=Db.num(delivery,"state_ts"))) db.update("UPDATE notification_delivery SET state=?,state_ts=? WHERE target_id=?",state,Math.max(ts,Db.num(delivery,"state_ts")),delivery.get("target_id"));
            audit.record(deviceId,"NOTIFICATION_EVENT",Db.str(delivery,"target_id"),state); accepted.add(eventId);
            push.afterCommit("notification-state",Map.of("notificationId",delivery.get("notification_id"),"deviceId",deviceId));
        }
        return Map.of("accepted",accepted);
    }
    private int rank(String state) { return switch(state) { case "PENDING"->0; case "RECEIVED"->1; case "SUBMITTED"->2; case "DISPLAYED"->3; default->4; }; }
    public Object templates() { return db.list("SELECT * FROM notification_template WHERE school_id=? ORDER BY name,id",school.id()); }
    @Transactional public Object template(String id,JsonNode body,String actor) {
        CampusValidation.object(body,"name","revision","content"); String name=CampusValidation.text(body,"name",128); long revision=CampusValidation.number(body,"revision",0,Long.MAX_VALUE-1);
        CampusValidation.object(body.path("content"),"title","body","priority","mode","ttlSeconds"); content(body.path("content"));
        // 学校行锁也覆盖模板首次创建时的并发。
        db.one("SELECT id FROM school WHERE id=? FOR UPDATE",school.id());
        var existing=db.one("SELECT * FROM notification_template WHERE id=?",id);
        if(existing!=null && !school.id().equals(Db.str(existing,"school_id"))) throw ApiException.denied();
        if((existing==null?0:Db.num(existing,"revision"))!=revision) throw CampusValidation.conflict("template changed");
        db.update("INSERT INTO notification_template(id,school_id,name,content,revision,updated_at) VALUES(?,?,?,?,?,?) ON DUPLICATE KEY UPDATE name=?,content=?,revision=?,updated_at=?",id,school.id(),name,json.write(body.path("content")),revision+1,Db.now(),name,json.write(body.path("content")),revision+1,Db.now());
        audit.record(actor,"NOTIFICATION_TEMPLATE_SAVE",id,"SUCCESS"); return Map.of("id",id,"revision",revision+1);
    }
}
