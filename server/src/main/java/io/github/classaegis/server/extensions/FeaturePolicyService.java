package io.github.classaegis.server.extensions;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.operations.OpsSupport;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.util.*;

@Service
public class FeaturePolicyService {
    private final FeatureSupport f; private final CommandService commands;
    public FeaturePolicyService(FeatureSupport f,CommandService commands) { this.f=f;this.commands=commands; }
    public Object catalog() { return Map.of("policyFeatures",FeatureSchema.FEATURES,"actions",FeatureSchema.ACTIONS,"protocolVersion",1,"delivery","SIGNED_COMMAND","clientImplementation","REQUIRED"); }
    public Object policies(String feature,int offset,int limit) {
        OpsSupport.page(offset,limit);if(!feature.isEmpty() && !FeatureSchema.FEATURES.containsKey(feature)) throw ApiException.invalid("策略类型无效");
        return f.page(f.db.list("SELECT * FROM feature_policy WHERE school_id=? AND (?='' OR feature=?) ORDER BY updated_at DESC,id LIMIT ? OFFSET ?",f.school.id(),feature,feature,limit,offset),f.db.count("SELECT COUNT(*) FROM feature_policy WHERE school_id=? AND (?='' OR feature=?)",f.school.id(),feature,feature),offset,limit);
    }
    @Transactional public Object save(String id,JsonNode b,String actor) {
        FeatureSchema.object(b,"name","feature","enabled","config","deviceIds","revision");f.lock();f.user(actor);
        String name=FeatureSchema.text(b,"name",100),feature=FeatureSchema.text(b,"feature",24);boolean enabled=FeatureSchema.bool(b,"enabled");
        FeatureSchema.config(feature,b.path("config"));var targets=f.ids(b,"deviceIds",!enabled);f.devices(targets);
        var config=b.path("config");var assets=new ArrayList<String>();String wallpaper=config.path("lockWallpaperId").asText();if(!wallpaper.isEmpty())assets.add(wallpaper);
        for(var n:config.path("screenshotTemplateIds"))assets.add(n.asText());
        for(String asset:assets)if(f.db.count("SELECT COUNT(*) FROM feature_asset WHERE id=? AND school_id=? AND kind=?",asset,f.school.id(),feature.equals("desktop")?"LOCK_WALLPAPER":"WINDOW_TEMPLATE")!=1)throw ApiException.invalid("引用的壁纸或截图模板不存在");
        if(feature.equals("risk")) for(String level:List.of("LOW","MEDIUM","HIGH")) for(String user:f.ids(b.path("config").path("recipients"),level,true)) f.user(user);
        if(feature.equals("popup") && enabled && b.path("config").path("superBlock").asBoolean() && b.path("config").path("superBlockUntil").longValue()<=Db.now()) throw ApiException.invalid("超级拦截结束时间已过期");
        if(id==null) {
            id=Db.id();f.db.update("INSERT INTO feature_policy(id,school_id,feature,name,enabled,config,device_ids,updated_at,updated_by) VALUES(?,?,?,?,?,?,?,?,?)",id,f.school.id(),feature,name,enabled,f.json.write(b.path("config")),f.json.write(targets),Db.now(),actor);
        } else {
            var old=f.row("feature_policy",id,true);FeatureSupport.revision(old,b);
            if(!feature.equals(Db.str(old,"feature"))) throw ApiException.invalid("策略类型不能更改");
            var oldTargets=f.json.read(Db.str(old,"device_ids"));
            if(Db.num(old,"queued_revision")>0 && !new HashSet<>(f.ids(f.json.read("{\"ids\":"+oldTargets+"}"),"ids",true)).equals(new HashSet<>(targets))) throw new ApiException(409,"E_TARGETS_LOCKED","已下发策略不能直接更换设备；先停用并下发原策略，再新建策略");
            f.db.update("UPDATE feature_policy SET name=?,enabled=?,config=?,device_ids=?,revision=revision+1,updated_at=?,updated_by=? WHERE id=?",name,enabled,f.json.write(b.path("config")),f.json.write(targets),Db.now(),actor,id);
        }
        f.db.update("""
            INSERT INTO feature_policy_revision(policy_id,revision,name,enabled,config,device_ids,updated_at,updated_by)
            SELECT id,revision,name,enabled,config,device_ids,updated_at,updated_by FROM feature_policy WHERE id=?
            """,id);
        f.audit.record(actor,"FEATURE_POLICY_SAVE",id,"SUCCESS");return f.row("feature_policy",id,false);
    }
    @Transactional(readOnly=true)
    public Object history(String id,int offset,int limit) {
        OpsSupport.page(offset,limit);
        var current=f.row("feature_policy",id,false);
        var items=f.db.list("SELECT * FROM feature_policy_revision WHERE policy_id=? ORDER BY revision DESC LIMIT ? OFFSET ?",id,limit,offset);
        return Map.of("current",current,"items",items,"total",f.db.count("SELECT COUNT(*) FROM feature_policy_revision WHERE policy_id=?",id));
    }
    @Transactional public Object restore(String id,JsonNode body,String actor) {
        f.lock();
        var current=f.row("feature_policy",id,true);
        FeatureSupport.revision(current,body);
        var version=body.path("sourceRevision");
        if(!version.isIntegralNumber() || !version.canConvertToLong() || version.longValue()<1
            || version.longValue()>=Db.num(current,"revision")) throw ApiException.invalid("请选择历史版本");
        String note=OpsSupport.text(body,"note",200);
        var source=f.db.one("SELECT * FROM feature_policy_revision WHERE policy_id=? AND revision=?",id,version.longValue());
        if(source==null) throw new ApiException(404,"E_NOT_FOUND","历史版本不存在");
        var draft=f.json.mapper.valueToTree(Map.of("name",source.get("name"),"feature",current.get("feature"),
            "enabled",source.get("enabled"),"config",f.json.read(Db.str(source,"config")),
            "deviceIds",f.json.read(Db.str(source,"device_ids")),"revision",current.get("revision")));
        var restored=save(id,draft,actor);
        f.db.update("UPDATE feature_policy_revision SET restored_from=?,note=? WHERE policy_id=? AND revision=?",
            version.longValue(),note,id,Db.num(current,"revision")+1);
        f.audit.record(actor,"FEATURE_POLICY_RESTORE",id,"SUCCESS");
        return restored;
    }
    public Object conflicts(String id) {
        return conflicts(f.row("feature_policy",id,false));
    }
    private List<Map<String,Object>> conflicts(Map<String,Object> policy) {
        if(!Boolean.TRUE.equals(policy.get("enabled"))) return List.of();
        var targets=f.ids(f.json.read("{\"ids\":"+Db.str(policy,"device_ids")+"}"),"ids",true);
        var config=f.json.read(Db.str(policy,"config"));
        var candidates=f.db.list("""
            SELECT id,name,revision,config,device_ids FROM feature_policy
            WHERE school_id=? AND feature=? AND enabled=TRUE AND id<>?
            AND JSON_OVERLAPS(device_ids,?) ORDER BY name,id
            """,f.school.id(),policy.get("feature"),policy.get("id"),f.json.write(targets));
        var found=new ArrayList<Map<String,Object>>();
        for(var other:candidates) {
            if(config.equals(f.json.read(Db.str(other,"config")))) continue;
            var otherTargets=f.ids(f.json.read("{\"ids\":"+Db.str(other,"device_ids")+"}"),"ids",true);
            found.add(Map.of("id",other.get("id"),"name",other.get("name"),"revision",other.get("revision"),
                "deviceIds",targets.stream().filter(otherTargets::contains).toList()));
        }
        return found;
    }
    @Transactional public Object apply(String id,JsonNode b,String actor) {
        return applyReviewed(id,b,actor,null);
    }
    @Transactional public Object applyReviewed(String id,JsonNode b,String actor,String approval) {
        FeatureSchema.object(b,"revision","requestId");f.lock();f.user(actor);
        String request=FeatureSchema.text(b,"requestId",36);var identity=f.json.mapper.valueToTree(Map.of("action","POLICY_APPLY","id",id,"body",b));
        var replay=f.replay(actor,request,identity);if(replay!=null)return replay;
        var row=f.row("feature_policy",id,true);FeatureSupport.revision(row,b);
        if(!conflicts(row).isEmpty()) throw new ApiException(409,"E_POLICY_CONFLICT","同类启用策略在目标设备上存在不同配置，请处理冲突后发布");
        var targetBody=f.json.read("{\"deviceIds\":"+Db.str(row,"device_ids")+"}");var targets=f.ids(targetBody,"deviceIds",false);
        var p=f.json.mapper.valueToTree(Map.of("policyId",id,"revision",Db.num(row,"revision"),"feature",Db.str(row,"feature"),"enabled",row.get("enabled"),"config",f.json.read(Db.str(row,"config"))));
        if(Db.str(row,"feature").equals("network")) throw ApiException.invalid("探测目标请从网络诊断创建任务，无需下发策略");
        if(p.path("enabled").asBoolean() && p.path("feature").asText().equals("popup") && p.path("config").path("superBlock").asBoolean() && p.path("config").path("superBlockUntil").longValue()<=Db.now()) throw ApiException.invalid("超级拦截设置已过期");
        var result=approval==null?commands.createExtension(targets,"FEATURE_POLICY_APPLY",p,Db.now()+600000,actor):
            commands.createReviewedExtension(targets,"FEATURE_POLICY_APPLY",p,Db.now()+600000,actor,approval);
        f.db.update("UPDATE feature_policy SET queued_revision=? WHERE id=?",Db.num(row,"revision"),id);
        f.remember(Db.id(),actor,request,identity,"POLICY_APPLY",result.get("taskId").toString(),result,null,Db.now()+600000);
        return result;
    }
    @Transactional public Object action(JsonNode b,String actor) {
        return actionReviewed(b,actor,null);
    }
    @Transactional public Object actionReviewed(JsonNode b,String actor,String approval) {
        FeatureSchema.object(b,"action","parameters","deviceIds","requestId");f.lock();f.user(actor);
        String action=FeatureSchema.choice(b,"action",FeatureSchema.ACTIONS),request=FeatureSchema.text(b,"requestId",36);var replay=f.replay(actor,request,b);if(replay!=null)return replay;
        var ids=f.ids(b,"deviceIds",false);f.devices(ids);var p=b.path("parameters");String secret=null,id=Db.id();
        switch(action) {
            case "OS_ACTIVATE" -> {
                if(!Db.str(f.user(actor),"role").equals("ADMIN")) throw ApiException.denied();
                FeatureSchema.object(p,"activationKey");String key=FeatureSchema.text(p,"activationKey",64);
                if(!key.matches("[A-Za-z0-9]{5}(?:-[A-Za-z0-9]{5}){4}")) throw ApiException.invalid("请输入合法的五段产品密钥");
                secret=f.secrets.encrypt(key);p=f.json.mapper.valueToTree(Map.of("activationRef",id));
            }
            case "SOFTWARE_UNINSTALL","SOFTWARE_DISABLE" -> {
                FeatureSchema.command(action,p);String app=FeatureSchema.text(p,"appId",128);
                for(String device:ids) {
                    var inv=f.db.one("SELECT apps FROM feature_inventory WHERE device_id=? AND school_id=?",device,f.school.id());
                    if(inv==null || !java.util.stream.StreamSupport.stream(f.json.read(Db.str(inv,"apps")).spliterator(),false).anyMatch(a->a.path("appId").asText().equals(app))) throw ApiException.invalid("软件不在目标设备最新清单中");
                    boolean allowed=false;
                    for(var rule:f.db.list("SELECT device_ids,config FROM feature_policy WHERE school_id=? AND feature='software' AND enabled=TRUE",f.school.id())) {
                        if(f.json.read(Db.str(rule,"device_ids")).toString().contains("\""+device+"\"") && f.json.read(Db.str(rule,"config")).path("allowUninstall").asBoolean()) allowed=true;
                    }
                    if(action.equals("SOFTWARE_UNINSTALL") && !allowed) throw new ApiException(409,"E_UNINSTALL_DISABLED","目标设备未配置允许卸载的软件维护策略");
                }
            }
            case "NETWORK_PROBE" -> {
                FeatureSchema.object(p,"policyId");var policy=f.row("feature_policy",FeatureSchema.text(p,"policyId",36),false);
                if(!Db.str(policy,"feature").equals("network") || !Boolean.TRUE.equals(policy.get("enabled"))) throw ApiException.invalid("请选择启用的网络探测目标");
                var targetIds=f.json.read("{\"ids\":"+Db.str(policy,"device_ids")+"}");if(!f.ids(targetIds,"ids",false).containsAll(ids)) throw ApiException.denied();
                p=f.json.read(Db.str(policy,"config"));
            }
            default -> FeatureSchema.command(action,p);
        }
        var result=approval==null?commands.createExtension(ids,action,p,Db.now()+600000,actor):
            commands.createReviewedExtension(ids,action,p,Db.now()+600000,actor,approval);
        f.remember(id,actor,request,b,action,result.get("taskId").toString(),result,secret,Db.now()+600000);return result;
    }
    public Object jobs(int offset,int limit) {
        OpsSupport.page(offset,limit);
        return f.page(f.db.list("SELECT r.id,r.action,r.task_id,r.created_at,r.expires_at,t.device_id,d.name,d.sn,t.status,t.result,t.error FROM feature_request r JOIN command_target t ON t.task_id=r.task_id JOIN device d ON d.id=t.device_id WHERE r.school_id=? ORDER BY r.created_at DESC,r.id,t.id LIMIT ? OFFSET ?",f.school.id(),limit,offset),f.db.count("SELECT COUNT(*) FROM feature_request r JOIN command_target t ON t.task_id=r.task_id WHERE r.school_id=?",f.school.id()),offset,limit);
    }
    public Object activation(String device,String ref) {
        var r=f.db.one("SELECT r.secret_cipher FROM feature_request r JOIN command_target t ON t.task_id=r.task_id WHERE r.id=? AND r.school_id=? AND r.action='OS_ACTIVATE' AND t.device_id=? AND r.expires_at>? AND t.status IN ('PENDING','DELIVERED','EXECUTING')",ref,f.school.id(),device,Db.now());
        if(r==null || r.get("secret_cipher")==null) throw ApiException.denied();
        return Map.of("activationKey",f.secrets.decrypt(Db.str(r,"secret_cipher"))); // 不写入响应缓存、审计或云outbox。
    }
}
