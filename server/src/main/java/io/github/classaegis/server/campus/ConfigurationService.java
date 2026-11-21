package io.github.classaegis.server.campus;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.auth.SchoolContext;
import io.github.classaegis.server.common.*;
import io.github.classaegis.server.push.EventPush;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.util.*;

@Service
public class ConfigurationService {
    private final Db db; private final Json json; private final SchoolContext school; private final AuditService audit; private final EventPush push;
    public ConfigurationService(Db db,Json json,SchoolContext school,AuditService audit,EventPush push) { this.db=db; this.json=json; this.school=school; this.audit=audit; this.push=push; }
    void lockDevice(String id) {
        if(db.one("SELECT id FROM device WHERE id=? AND school_id=? FOR UPDATE",id,school.id())==null) throw CampusValidation.missing("device");
    }
    Map<String,Object> row(String id) {
        var row=db.one("SELECT * FROM device_configuration WHERE device_id=? FOR UPDATE",id);
        return row==null?Map.of("device_id",id,"revision",0L,"desired","{}","observed","{}","applied_revision",0L,"report_ts",0L,"last_sync_at",0L):row;
    }
    public Map<String,Object> detail(String id) {
        if(db.one("SELECT id FROM device WHERE id=? AND school_id=?",id,school.id())==null) throw CampusValidation.missing("device");
        return view(row(id));
    }
    public Object list(int offset,int limit) {
        CampusValidation.page(offset,limit);
        var rows=db.list("SELECT d.id device_id,d.name,d.sn,d.online,c.revision,c.desired,c.applied_revision,c.observed,c.report_ts,c.last_sync_at,c.apply_error FROM device d LEFT JOIN device_configuration c ON c.device_id=d.id WHERE d.school_id=? ORDER BY d.sn LIMIT ? OFFSET ?",school.id(),limit,offset);
        return rows.stream().map(row -> {
            if(row.get("revision")==null) { row.put("revision",0L);row.put("desired","{}");row.put("applied_revision",0L);row.put("observed","{}");row.put("last_sync_at",0L); }
            return view(row);
        }).toList();
    }
    private Map<String,Object> view(Map<String,Object> row) {
        var result=new LinkedHashMap<String,Object>(); result.put("deviceId",row.get("device_id"));
        if(row.containsKey("sn")) { result.put("name",row.get("name")); result.put("sn",row.get("sn")); result.put("online",row.get("online")); }
        result.put("revision",row.get("revision")); result.put("desired",json.read(Db.str(row,"desired")));
        result.put("appliedRevision",row.get("applied_revision")); result.put("observed",json.read(Db.str(row,"observed")));
        result.put("lastSyncAt",row.get("last_sync_at")); result.put("error",row.get("apply_error"));
        String state=!Db.str(row,"apply_error").isEmpty()?"FAILED":Db.num(row,"revision")==Db.num(row,"applied_revision")?"APPLIED":"PENDING";
        if(state.equals("APPLIED")) {
            var desired=json.read(Db.str(row,"desired")).path("audio"); var observed=json.read(Db.str(row,"observed")).path("audio");
            for(String key:List.of("volume","muted")) if(desired.has(key) && !desired.path(key).equals(observed.path(key))) state="DRIFTED";
        }
        result.put("state",state);
        return result;
    }
    @Transactional public Object preview(JsonNode body,String actor) {
        CampusValidation.object(body,"deviceIds","patch"); var ids=CampusValidation.devices(body);
        var patch=body.path("patch"); ConfigurationPolicy.validate(patch,true);
        var entries=new ArrayList<Map<String,Object>>();
        for(String id:ids) {
            lockDevice(id); var row=row(id); var before=json.read(Db.str(row,"desired")); var after=json.read(json.write(ConfigurationPolicy.merge(before,patch)));
            entries.add(Map.of("deviceId",id,"revision",Db.num(row,"revision"),"before",before,"after",after,"changed",!before.equals(after)));
        }
        String id=Db.id(); long now=Db.now(), expires=now+600000;
        db.update("INSERT INTO configuration_preview(id,school_id,actor,snapshot,created_at,expires_at) VALUES(?,?,?,?,?,?)",id,school.id(),actor,json.write(entries),now,expires);
        return Map.of("previewId",id,"expiresAt",expires,"entries",entries);
    }
    @Transactional public Object apply(String previewId,String actor) {
        var preview=db.one("SELECT * FROM configuration_preview WHERE id=? AND school_id=? FOR UPDATE",previewId,school.id());
        if(preview==null) throw CampusValidation.missing("preview");
        if(!actor.equals(Db.str(preview,"actor"))) throw ApiException.denied();
        if(preview.get("applied_at")!=null) return json.read(Db.str(preview,"result"));
        if(Db.num(preview,"expires_at")<=Db.now()) throw CampusValidation.conflict("preview expired; preview again");
        var entries=json.read(Db.str(preview,"snapshot"));
        // 先锁定并核验整批，再执行任意修改；异常回滚整批。
        for(var entry:entries) {
            String id=entry.path("deviceId").asText(); lockDevice(id);
            if(Db.num(row(id),"revision")!=entry.path("revision").longValue()) throw CampusValidation.conflict("configuration changed for device "+id);
        }
        var results=new ArrayList<Map<String,Object>>(); long now=Db.now();
        for(var entry:entries) {
            String id=entry.path("deviceId").asText(); long revision=entry.path("revision").longValue();
            if(entry.path("changed").asBoolean()) {
                revision++;
                db.update("INSERT INTO device_configuration(device_id,revision,desired,observed,updated_at) VALUES(?,?,?,'{}',?) ON DUPLICATE KEY UPDATE revision=?,desired=?,apply_error=NULL,updated_at=?",id,revision,json.write(entry.path("after")),now,revision,json.write(entry.path("after")),now);
            }
            results.add(Map.of("deviceId",id,"revision",revision,"changed",entry.path("changed").asBoolean()));
        }
        var result=Map.of("previewId",previewId,"entries",results);
        db.update("UPDATE configuration_preview SET applied_at=?,result=? WHERE id=?",now,json.write(result),previewId);
        audit.record(actor,"CONFIGURATION_APPLY",previewId,"SUCCESS"); push.afterCommit("configuration-updated",result); return result;
    }
    @Transactional public Object sync(String id,JsonNode body) {
        CampusValidation.object(body,"appliedRevision","observed","error","ts");
        long revision=CampusValidation.number(body,"appliedRevision",0,Long.MAX_VALUE),ts=CampusValidation.number(body,"ts",1,Db.now()+300000);
        var observed=body.path("observed"); CampusValidation.object(observed,"audio");
        ConfigurationPolicy.validate(observed,false);
        String error=body.has("error")?CampusValidation.text(body,"error",256):null;
        lockDevice(id); var row=row(id); long desired=Db.num(row,"revision");
        if(revision>desired) throw ApiException.invalid("appliedRevision exceeds desired revision");
        if(ts>Db.num(row,"report_ts") && revision>=Db.num(row,"applied_revision")) {
            db.update("INSERT INTO device_configuration(device_id,revision,desired,applied_revision,observed,report_ts,last_sync_at,apply_error,updated_at) VALUES(?,0,'{}',?,?,?,?,?,?) ON DUPLICATE KEY UPDATE applied_revision=?,observed=?,report_ts=?,last_sync_at=?,apply_error=?",id,revision,json.write(observed),ts,Db.now(),error,Db.now(),revision,json.write(observed),ts,Db.now(),error);
        }
        return Map.of("revision",desired,"desired",json.read(Db.str(row,"desired")),"serverTime",Db.now());
    }
}
