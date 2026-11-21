package io.github.classaegis.server.extensions;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.auth.*;
import io.github.classaegis.server.common.*;
import io.github.classaegis.server.operations.OpsSupport;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import java.util.*;

@Component
public class FeatureSupport {
    final Db db; final Json json; final SchoolContext school; final AuditService audit; final Secrets secrets;
    public FeatureSupport(Db db,Json json,SchoolContext school,AuditService audit,Secrets secrets) { this.db=db;this.json=json;this.school=school;this.audit=audit;this.secrets=secrets; }
    void lock() { db.one("SELECT id FROM school WHERE id=? FOR UPDATE",school.id()); }
    Map<String,Object> row(String table,String id,boolean lock) {
        if(!Set.of("feature_policy","feature_teacher","feature_grant","feature_exit_request","feature_report","feature_request").contains(table)) throw new IllegalArgumentException();
        var r=db.one("SELECT * FROM "+table+" WHERE id=? AND school_id=?"+(lock?" FOR UPDATE":""),id,school.id());
        if(r==null) throw new ApiException(404,"E_NOT_FOUND","记录不存在");return r;
    }
    Map<String,Object> device(String id) {
        var d=db.one("SELECT id,sn,name,capabilities FROM device WHERE id=? AND school_id=?",id,school.id());
        if(d==null) throw new ApiException(404,"E_DEVICE_NOT_FOUND","设备不存在");return d;
    }
    void devices(List<String> ids) { for(String id:ids) { if(!OpsSupport.requestId(id).equals(id))throw ApiException.invalid("设备ID须使用规范UUID格式");device(id); } }
    void rooms(List<String> ids) {
        for(String id:ids) if(db.count("SELECT COUNT(*) FROM campus_place WHERE id=? AND school_id=? AND kind='ROOM'",id,school.id())!=1) throw ApiException.invalid("教室不存在或不属于本校");
    }
    Map<String,Object> user(String id) {
        var u=db.one("SELECT id,username,display_name,role FROM sys_user WHERE id=? AND school_id=? AND enabled=TRUE",id,school.id());
        if(u==null) throw ApiException.denied();return u;
    }
    List<String> ids(JsonNode b,String key,boolean empty) { return FeatureSchema.strings(b,key,100,36,empty); }
    String digest(JsonNode b) { return Secrets.hash(io.github.classaegis.server.command.CommandProtocol.canonicalPayload(json.write(b))); }
    JsonNode replay(String actor,String requestId,JsonNode body) {
        var r=db.one("SELECT request_hash,response FROM feature_request WHERE school_id=? AND actor=? AND request_id=? FOR UPDATE",school.id(),actor,OpsSupport.requestId(requestId));
        if(r==null) return null;
        if(!Secrets.equal(Db.str(r,"request_hash"),digest(body))) throw new ApiException(409,"E_REQUEST_CONFLICT","相同requestId的请求体不能改变");
        return json.read(Db.str(r,"response"));
    }
    void remember(String id,String actor,String requestId,JsonNode body,String action,String taskId,Object response,String secret,long expiry) {
        db.update("INSERT INTO feature_request(id,school_id,actor,request_id,request_hash,action,task_id,response,secret_cipher,expires_at,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
            id,school.id(),actor,requestId,digest(body),action,taskId,json.write(response),secret,expiry,Db.now());
    }
    Map<String,Object> page(List<Map<String,Object>> items,long count,int offset,int limit) { return Map.of("items",items,"total",count,"offset",offset,"limit",limit); }
    static void revision(Map<String,Object> row,JsonNode b) { OpsSupport.revision(row,b); }
}
