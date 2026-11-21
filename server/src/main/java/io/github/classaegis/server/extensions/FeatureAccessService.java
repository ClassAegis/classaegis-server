package io.github.classaegis.server.extensions;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.operations.OpsSupport;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.util.*;

@Service
public class FeatureAccessService {
    private final FeatureSupport f;
    public FeatureAccessService(FeatureSupport f) { this.f=f; }
    public Object directory() {
        return Map.of("teachers",f.db.list("SELECT * FROM feature_teacher WHERE school_id=? ORDER BY name,id",f.school.id()),
            "grants",f.db.list("SELECT * FROM feature_grant WHERE school_id=? ORDER BY teacher_id,source,id",f.school.id()),
            "rooms",f.db.list("SELECT id,name FROM campus_place WHERE school_id=? AND kind='ROOM' ORDER BY name,id",f.school.id()),
            "users",f.db.list("SELECT id,display_name,username,role FROM sys_user WHERE school_id=? AND enabled=TRUE ORDER BY username",f.school.id()),
            "clearRevision",clearRevision());
    }
    @Transactional public Object teacher(String id,JsonNode b,String actor) {
        FeatureSchema.object(b,"name","subject","userId","appointments","syncEnabled","revision");f.lock();f.user(actor);
        String name=FeatureSchema.text(b,"name",64),subject=FeatureSchema.text(b,"subject",64),user=FeatureSchema.optional(b,"userId",36);boolean sync=FeatureSchema.bool(b,"syncEnabled");
        if(!user.isEmpty()) {
            f.user(user);
            if(f.db.count("SELECT COUNT(*) FROM feature_teacher WHERE school_id=? AND user_id=? AND id<>?",f.school.id(),user,id==null?"":id)>0)throw new ApiException(409,"E_ACCOUNT_BOUND","该账号已绑定教师");
        }
        var appointments=b.path("appointments");if(!appointments.isArray() || appointments.size()>3)throw ApiException.invalid("最多三个职务");
        var roles=new HashSet<String>();for(var a:appointments) {
            FeatureSchema.object(a,"role","roomIds");String role=FeatureSchema.choice(a,"role",Set.of("HEAD_TEACHER","SUBJECT_TEACHER","DIRECTOR"));
            if(!roles.add(role))throw ApiException.invalid("职务不能重复");f.rooms(f.ids(a,"roomIds",false));
        }
        if(id==null) {
            if(f.db.count("SELECT COUNT(*) FROM feature_teacher WHERE school_id=?",f.school.id())>=500)throw ApiException.invalid("首版教师目录上限500");
            id=Db.id();f.db.update("INSERT INTO feature_teacher(id,school_id,user_id,name,subject,appointments,sync_enabled,updated_at) VALUES(?,?,?,?,?,?,?,?)",id,f.school.id(),user.isEmpty()?null:user,name,subject,f.json.write(appointments),sync,Db.now());
        } else {
            FeatureSupport.revision(f.row("feature_teacher",id,true),b);
            f.db.update("UPDATE feature_teacher SET user_id=?,name=?,subject=?,appointments=?,sync_enabled=?,revision=revision+1,updated_at=? WHERE id=?",user.isEmpty()?null:user,name,subject,f.json.write(appointments),sync,Db.now(),id);
        }
        sync(id);f.audit.record(actor,"FEATURE_TEACHER_SAVE",id,"SUCCESS");return f.row("feature_teacher",id,false);
    }
    void sync(String teacher) {
        var row=f.row("feature_teacher",teacher,true);f.db.update("DELETE FROM feature_grant WHERE teacher_id=? AND source='SYNC'",teacher);
        if(!Boolean.TRUE.equals(row.get("sync_enabled")))return;
        var ids=new TreeSet<String>();for(var a:f.json.read(Db.str(row,"appointments")))for(var r:a.path("roomIds"))ids.add(r.asText());
        if(!ids.isEmpty())f.db.update("INSERT INTO feature_grant(id,school_id,teacher_id,room_ids,actions,source,expires_at) VALUES(?,?,?,?,?,'SYNC',?)",Db.id(),f.school.id(),teacher,f.json.write(ids),"[\"view\"]",4102444800000L);
    }
    @Transactional public Object syncAll(String actor) {
        f.lock();f.user(actor);for(var row:f.db.list("SELECT id FROM feature_teacher WHERE school_id=? ORDER BY id",f.school.id()))sync(Db.str(row,"id"));
        f.audit.record(actor,"FEATURE_SCOPES_SYNC","teacher-directory","SUCCESS");return directory();
    }
    @Transactional public Object grant(String id,JsonNode b,String actor) {
        FeatureSchema.object(b,"teacherId","roomIds","actions","expiresAt","revision");f.lock();f.user(actor);
        String teacher=FeatureSchema.text(b,"teacherId",36);f.row("feature_teacher",teacher,false);var rooms=f.ids(b,"roomIds",false);f.rooms(rooms);
        var actions=FeatureSchema.strings(b,"actions",7,20,false);
        if(!actions.contains("view") || !Set.of("view","listen","capture","evaluate","control","talk","release").containsAll(actions))throw ApiException.invalid("授权须包含查看，且动作须有效");
        long expiry=FeatureSchema.number(b,"expiresAt",Db.now()+1000,Db.now()+366L*86400000);
        if(id==null) {
            if(f.db.count("SELECT COUNT(*) FROM feature_grant WHERE school_id=?",f.school.id())>=2000)throw ApiException.invalid("首版授权上限2000");
            id=Db.id();f.db.update("INSERT INTO feature_grant(id,school_id,teacher_id,room_ids,actions,source,expires_at) VALUES(?,?,?,?,?,'MANUAL',?)",id,f.school.id(),teacher,f.json.write(rooms),f.json.write(actions),expiry);
        } else {
            var old=f.row("feature_grant",id,true);if(Db.str(old,"source").equals("SYNC"))throw new ApiException(409,"E_SYNC_READ_ONLY","同步授权由职务来源维护，不能手改");FeatureSupport.revision(old,b);
            f.db.update("UPDATE feature_grant SET teacher_id=?,room_ids=?,actions=?,expires_at=?,revision=revision+1 WHERE id=?",teacher,f.json.write(rooms),f.json.write(actions),expiry,id);
        }
        f.audit.record(actor,"FEATURE_GRANT_SAVE",id,"SUCCESS");return f.row("feature_grant",id,false);
    }
    @Transactional public void revoke(String id,long revision,String actor) {
        f.lock();f.user(actor);var g=f.row("feature_grant",id,true);if(Db.str(g,"source").equals("SYNC"))throw new ApiException(409,"E_SYNC_READ_ONLY","请修改职务范围或停用同步");
        if(Db.num(g,"revision")!=revision)throw new ApiException(409,"E_REVISION_CONFLICT","授权已变更");
        f.db.update("DELETE FROM feature_grant WHERE id=?",id);f.audit.record(actor,"FEATURE_GRANT_REVOKE",id,"SUCCESS");
    }
    String clearRevision() { return Secrets.hash(f.json.write(f.db.list("SELECT id,revision,source FROM feature_grant WHERE school_id=? ORDER BY id",f.school.id()))); }
    @Transactional public Object clear(JsonNode b,String actor) {
        FeatureSchema.object(b,"requestId","source","clearRevision");f.lock();f.user(actor);String req=FeatureSchema.text(b,"requestId",36);var replay=f.replay(actor,req,b);if(replay!=null)return replay;
        String source=FeatureSchema.choice(b,"source",Set.of("MANUAL","APPLICATION","ALL_MANUAL"));
        if(!clearRevision().equals(FeatureSchema.text(b,"clearRevision",64)))throw new ApiException(409,"E_REVISION_CONFLICT","授权目录已变更，请重新确认清空范围");
        int count=f.db.update("DELETE FROM feature_grant WHERE school_id=? AND source IN ('MANUAL','APPLICATION') AND (?='ALL_MANUAL' OR source=?)",f.school.id(),source,source);
        var response=Map.of("deleted",count,"source",source);f.remember(Db.id(),actor,req,b,"GRANTS_CLEAR",null,response,null,Db.now());f.audit.record(actor,"FEATURE_GRANTS_CLEAR","teacher-directory","SUCCESS");return response;
    }
    static Map<String,Object> defaultPreferences() { return Map.of("riskNotifications",true,"minLevel","LOW","quietStart","22:00","quietEnd","07:00","timezone","Asia/Shanghai"); }
    public Object profile(String actor) {
        var user=f.user(actor);var row=f.db.one("SELECT * FROM feature_profile WHERE user_id=? AND school_id=?",actor,f.school.id());
        return Map.of("user",user,"revision",row==null?0:Db.num(row,"revision"),"preferences",row==null?defaultPreferences():f.json.read(Db.str(row,"config")),
            "grants",f.db.list("SELECT g.* FROM feature_grant g JOIN feature_teacher t ON t.id=g.teacher_id WHERE t.user_id=? AND t.school_id=? AND g.expires_at>?",actor,f.school.id(),Db.now()),
            "unread",f.db.count("SELECT COUNT(*) FROM feature_alert WHERE school_id=? AND user_id=? AND read_at IS NULL",f.school.id(),actor));
    }
    @Transactional public Object profile(JsonNode b,String actor) {
        FeatureSchema.object(b,"revision","displayName","preferences");f.lock();f.user(actor);var p=b.path("preferences");
        FeatureSchema.object(p,"riskNotifications","minLevel","quietStart","quietEnd","timezone");FeatureSchema.bool(p,"riskNotifications");FeatureSchema.choice(p,"minLevel",Set.of("LOW","MEDIUM","HIGH"));FeatureSchema.time(p,"quietStart");FeatureSchema.time(p,"quietEnd");
        try{java.time.ZoneId.of(FeatureSchema.text(p,"timezone",64));}catch(Exception e){throw ApiException.invalid("时区无效");}
        long revision=FeatureSchema.number(b,"revision",0,Long.MAX_VALUE);String name=FeatureSchema.text(b,"displayName",128);
        var old=f.db.one("SELECT revision FROM feature_profile WHERE user_id=?",actor);if((old==null?0:Db.num(old,"revision"))!=revision)throw new ApiException(409,"E_REVISION_CONFLICT","个人设置已修改，请刷新");
        f.db.update("INSERT INTO feature_profile(user_id,school_id,config,revision) VALUES(?,?,?,1) ON DUPLICATE KEY UPDATE config=VALUES(config),revision=revision+1",actor,f.school.id(),f.json.write(p));
        f.db.update("UPDATE sys_user SET display_name=? WHERE id=? AND school_id=?",name,actor,f.school.id());f.audit.record(actor,"FEATURE_PROFILE_SAVE",actor,"SUCCESS");return profile(actor);
    }
    public Object alerts(String actor,int offset,int limit) {
        f.user(actor);OpsSupport.page(offset,limit);
        return f.page(f.db.list("SELECT a.*,r.body,r.occurred_at,d.name,d.sn FROM feature_alert a JOIN feature_report r ON r.id=a.report_id JOIN device d ON d.id=r.device_id WHERE a.school_id=? AND a.user_id=? ORDER BY a.created_at DESC,a.id LIMIT ? OFFSET ?",f.school.id(),actor,limit,offset),f.db.count("SELECT COUNT(*) FROM feature_alert WHERE school_id=? AND user_id=?",f.school.id(),actor),offset,limit);
    }
    @Transactional public Object readAlert(String id,String actor) {
        f.user(actor);if(f.db.update("UPDATE feature_alert SET read_at=COALESCE(read_at,?) WHERE id=? AND user_id=? AND school_id=?",Db.now(),id,actor,f.school.id())==0) {
            if(f.db.count("SELECT COUNT(*) FROM feature_alert WHERE id=? AND user_id=? AND school_id=?",id,actor,f.school.id())==0)throw new ApiException(404,"E_NOT_FOUND","通知不存在");
        }return Map.of("read",true);
    }
}
