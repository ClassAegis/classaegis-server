package io.github.classaegis.server.extensions;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.operations.OpsSupport;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.util.*;

@Service
public class FeatureExitService {
    private final FeatureSupport f;
    public FeatureExitService(FeatureSupport f) { this.f=f; }
    @Transactional public Object request(String device,JsonNode b) {
        FeatureSchema.object(b,"requestId","policyId","resourceId","reason");String id=OpsSupport.requestId(FeatureSchema.text(b,"requestId",36));
        f.db.one("SELECT id FROM device WHERE id=? FOR UPDATE",device);
        var old=f.db.one("SELECT * FROM feature_exit_request WHERE id=?",id);
        if(old!=null) {
            if(!Db.str(old,"device_id").equals(device) || !Db.str(old,"request_hash").equals(f.digest(b)))throw new ApiException(409,"E_REQUEST_CONFLICT","退出请求标识冲突");return view(old);
        }
        var policy=f.row("feature_policy",FeatureSchema.text(b,"policyId",36),false);boolean included=false;for(var n:f.json.read(Db.str(policy,"device_ids")))if(n.asText().equals(device))included=true;
        var config=f.json.read(Db.str(policy,"config"));
        if(!included || !Db.str(policy,"feature").equals("exit") || !Boolean.TRUE.equals(policy.get("enabled")) || !config.path("requireIdentity").asBoolean())throw new ApiException(409,"E_EXIT_POLICY_DISABLED","该设备未启用退出认证策略");
        if(f.db.count("SELECT COUNT(*) FROM feature_exit_request WHERE device_id=? AND state='PENDING' AND expires_at>?",device,Db.now())>=3)throw new ApiException(429,"E_RATE_LIMITED","已有待审核退出请求");
        String reason=FeatureSchema.text(b,"reason",200),resource=FeatureSchema.text(b,"resourceId",128);
        f.db.update("INSERT INTO feature_exit_request(id,school_id,device_id,request_hash,reason,resource_id,session_minutes,state,expires_at,created_at) VALUES(?,?,?,?,?,?,?,'PENDING',?,?)",id,f.school.id(),device,f.digest(b),reason,resource,config.path("maxSessionMinutes").intValue(),Db.now()+300000,Db.now());
        f.audit.record(device,"FEATURE_EXIT_REQUEST",id,"PENDING");return view(f.row("feature_exit_request",id,false));
    }
    Map<String,Object> view(Map<String,Object> row) {
        var result=new LinkedHashMap<String,Object>();result.put("id",row.get("id"));result.put("expiresAt",row.get("expires_at"));
        result.put("state",row.get("consumed_at")!=null?"CONSUMED":Db.num(row,"expires_at")<=Db.now()?"EXPIRED":row.get("state"));return result;
    }
    public Object list(int offset,int limit) {
        OpsSupport.page(offset,limit);
        return f.page(f.db.list("SELECT e.id,e.device_id,e.reason,e.resource_id,e.created_at,e.expires_at,e.decided_by,e.consumed_at,d.name,d.sn,CASE WHEN e.consumed_at IS NOT NULL THEN 'CONSUMED' WHEN e.expires_at<=? THEN 'EXPIRED' ELSE e.state END AS state FROM feature_exit_request e JOIN device d ON d.id=e.device_id WHERE e.school_id=? ORDER BY e.created_at DESC,e.id LIMIT ? OFFSET ?",Db.now(),f.school.id(),limit,offset),f.db.count("SELECT COUNT(*) FROM feature_exit_request WHERE school_id=?",f.school.id()),offset,limit);
    }
    boolean canRelease(String actor,String device) {
        String role=Db.str(f.user(actor),"role");if(Set.of("ADMIN","OPERATOR").contains(role))return true;
        var location=f.db.one("SELECT place_id FROM device_asset WHERE device_id=? AND school_id=?",device,f.school.id());if(location==null)return false;
        for(var g:f.db.list("SELECT g.actions,g.room_ids FROM feature_grant g JOIN feature_teacher t ON t.id=g.teacher_id WHERE t.user_id=? AND t.school_id=? AND g.expires_at>?",actor,f.school.id(),Db.now())) {
            boolean action=false,room=false;for(var n:f.json.read(Db.str(g,"actions")))if(n.asText().equals("release"))action=true;
            for(var n:f.json.read(Db.str(g,"room_ids")))if(n.asText().equals(Db.str(location,"place_id")))room=true;if(action && room)return true;
        }return false;
    }
    @Transactional public Object decide(String id,JsonNode b,String actor) {
        FeatureSchema.object(b,"decision");String decision=FeatureSchema.choice(b,"decision",Set.of("APPROVED","DENIED"));f.lock();var row=f.row("feature_exit_request",id,true);
        if(!canRelease(actor,Db.str(row,"device_id")))throw ApiException.denied();
        if(Db.num(row,"expires_at")<=Db.now())throw new ApiException(409,"E_EXIT_EXPIRED","退出请求已过期");
        if(!Db.str(row,"state").equals("PENDING")) {
            if(Db.str(row,"state").equals(decision) && Db.str(row,"decided_by").equals(actor))return view(row);
            throw new ApiException(409,"E_EXIT_DECIDED","请求已经审核");
        }
        f.db.update("UPDATE feature_exit_request SET state=?,decided_by=?,decided_at=? WHERE id=?",decision,actor,Db.now(),id);
        f.audit.record(actor,"FEATURE_EXIT_DECIDE",id,decision);return view(f.row("feature_exit_request",id,false));
    }
    @Transactional public Object consume(String device,String id,JsonNode b) {
        FeatureSchema.object(b,"requestId");String request=OpsSupport.requestId(FeatureSchema.text(b,"requestId",36));var r=f.row("feature_exit_request",id,true);
        if(!Db.str(r,"device_id").equals(device))throw ApiException.denied();
        if(r.get("consumed_at")!=null) {
            if(!Db.str(r,"consume_id").equals(request))throw new ApiException(409,"E_EXIT_CONSUMED","批准结果已核销");
        } else {
            if(!Db.str(r,"state").equals("APPROVED") || Db.num(r,"expires_at")<=Db.now())throw new ApiException(409,"E_EXIT_NOT_APPROVED","请求尚未批准或已过期");
            if(!canRelease(Db.str(r,"decided_by"),device))throw ApiException.denied(); // 核销时重新检查账号/授权是否仍有效。
            f.db.update("UPDATE feature_exit_request SET consume_id=?,consumed_at=? WHERE id=?",request,Db.now(),id);f.audit.record(device,"FEATURE_EXIT_CONSUME",id,"SUCCESS");r=f.row("feature_exit_request",id,false);
        }
        return Map.of("id",id,"allowed",true,"resourceId",Db.str(r,"resource_id"),"releaseUntil",Db.num(r,"consumed_at")+Db.num(r,"session_minutes")*60000);
    }
}
