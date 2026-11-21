package io.github.classaegis.server.device;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import tools.jackson.databind.JsonNode;
import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.auth.SchoolContext;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.cloud.CloudOutbox;
import io.github.classaegis.server.common.*;
import io.github.classaegis.server.push.EventPush;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Service
public class DeviceService {
    private final Db db; private final SchoolContext school; private final Secrets secrets; private final Json json;
    private final AuditService audit; private final CloudOutbox outbox; private final DeviceMapper mapper;
    private final MetricCache metricsCache; private final EventPush push; private final io.github.classaegis.server.command.DispatchSignal dispatch;
    public DeviceService(Db db, SchoolContext school, Secrets secrets, Json json, AuditService audit, CloudOutbox outbox, DeviceMapper mapper, MetricCache metricsCache, EventPush push,io.github.classaegis.server.command.DispatchSignal dispatch) {
        this.db=db; this.school=school; this.secrets=secrets; this.json=json; this.audit=audit; this.outbox=outbox; this.mapper=mapper; this.metricsCache=metricsCache; this.push=push; this.dispatch=dispatch;
    }
    public List<Device> list(int offset, int limit) {
        return list(offset, limit, null, null, null);
    }
    public List<Device> list(int offset, int limit, String query, Boolean online, String groupId) {
        if(offset<0 || limit<1 || limit>100) throw ApiException.invalid("invalid pagination");
        var wrapper=new QueryWrapper<Device>().eq("school_id", school.id());
        if(query!=null && !query.isBlank()) {
            String value=query.trim();
            if(value.length()>128) throw ApiException.invalid("query is too long");
            wrapper.and(w -> w.like("sn",value).or().like("name",value));
        }
        if(online!=null) wrapper.eq("online",online);
        if(groupId!=null && !groupId.isBlank()) wrapper.eq("group_id",groupId.trim());
        return mapper.selectList(wrapper.orderByAsc("sn").last("LIMIT " + Math.min(100,limit) + " OFFSET " + offset));
    }
    public Device detail(String id) {
        var device = mapper.selectOne(new QueryWrapper<Device>().eq("id",id).eq("school_id",school.id()));
        if(device==null) throw new ApiException(404,"E_NOT_FOUND","device not found"); return device;
    }
    @Transactional public Map<String,Object> activationCode(String actor, int validMinutes) {
        if(validMinutes<1 || validMinutes>1440) throw ApiException.invalid("validMinutes must be 1..1440");
        String code=secrets.token(); long expires=Db.now()+validMinutes*60000L;
        db.update("INSERT INTO activation_code(id,school_id,code_hash,expires_at,created_at) VALUES(?,?,?,?,?)",Db.id(),school.id(),Secrets.hash(code),expires,Db.now());
        audit.record(actor,"ACTIVATION_CODE_CREATE","activation-code","SUCCESS");
        return Map.of("activationCode",code,"expiresAt",expires);
    }
    @Transactional public Map<String,Object> activate(String schoolCode, String sn, String code, String protocol, String agentVersion) {
        validateSN(sn); if(!school.code().equals(schoolCode)) throw ApiException.denied();
        if(!"0.1".equals(protocol)) throw new ApiException(409,"E_VERSION_UNSUPPORTED","unsupported device protocol");
        var activation=db.one("SELECT * FROM activation_code WHERE code_hash=? AND school_id=? FOR UPDATE",Secrets.hash(code),school.id());
        if(activation==null || activation.get("used_at")!=null || Db.num(activation,"expires_at")<=Db.now()) throw ApiException.auth();
        if(db.count("SELECT COUNT(*) FROM device WHERE school_id=? AND sn=?",school.id(),sn)>0) throw new ApiException(409,"E_DUPLICATE","device already activated");
        String id=Db.id(), secret=secrets.token(), token=secrets.token(); long now=Db.now();
        db.update("INSERT INTO device(id,school_id,sn,name,agent_version,protocol_version,capabilities,metrics,activated_at,state_ts) VALUES(?,?,?,?,?,?,'[]','{}',?,?)",id,school.id(),sn,sn,agentVersion,protocol,now,now);
        db.update("INSERT INTO device_credential(device_id,secret_cipher,token_hash) VALUES(?,?,?)",id,secrets.encrypt(secret),Secrets.hash(token));
        db.update("UPDATE activation_code SET used_at=?,device_id=? WHERE id=?",now,id,Db.str(activation,"id"));
        audit.record(id,"DEVICE_ACTIVATE",id,"SUCCESS"); enqueueState(id);
        return Map.of("deviceSecret",secret,"mqttToken",token,"protocolVersion","0.1","agentVersion","0.1.0");
    }
    public static void validateSN(String sn) { if(sn==null || !sn.matches("[A-Za-z0-9_.:-]{1,128}") || "server".equals(sn)) throw ApiException.invalid("invalid SN"); }
    public Map<String,Object> authenticate(String sn, String token) {
        if(token==null || token.isBlank() || token.length()>256) throw ApiException.auth();
        var row=db.one("SELECT d.id,d.sn,d.school_id,c.* FROM device d JOIN device_credential c ON c.device_id=d.id WHERE d.school_id=? AND d.sn=?",school.id(),sn);
        String hash=Secrets.hash(token);
        if(row==null || !(Secrets.equal(hash,Db.str(row,"token_hash")) || (row.get("previous_valid_until")!=null && Db.num(row,"previous_valid_until")>Db.now() && Secrets.equal(hash,Db.str(row,"previous_token_hash"))))) throw ApiException.auth();
        return row;
    }
    @Transactional public JsonNode rotate(String sn, String bearer) {
        var auth=authenticate(sn,bearer); String id=Db.str(auth,"device_id");
        var row=db.one("SELECT * FROM device_credential WHERE device_id=? FOR UPDATE",id);
        String hash=Secrets.hash(bearer); long now=Db.now();
        if(row.get("rotation_at")!=null && now-Db.num(row,"rotation_at")<300000 && row.get("rotation_response")!=null)
            return json.read(secrets.decrypt(Db.str(row,"rotation_response")));
        if(!Secrets.equal(hash,Db.str(row,"token_hash"))) throw ApiException.auth();
        // 保持 HMAC secret 稳定：现有 Core 没有双密钥切换确认，轮换令牌不破坏已签名积压。
        String secret=secrets.decrypt(Db.str(row,"secret_cipher")), token=secrets.token();
        String response=json.write(Map.of("deviceSecret",secret,"mqttToken",token));
        db.update("UPDATE device_credential SET previous_token_hash=token_hash,previous_valid_until=?,token_hash=?,rotation_response=?,rotation_at=? WHERE device_id=?",now+300000,Secrets.hash(token),secrets.encrypt(response),now,id);
        audit.record(id,"DEVICE_TOKEN_ROTATE",id,"SUCCESS"); return json.read(response);
    }
    @Transactional public void heartbeat(String sn, JsonNode body) {
        if(!sn.equals(body.path("sn").asText())) throw ApiException.denied();
        var row=db.one("SELECT * FROM device WHERE school_id=? AND sn=? FOR UPDATE",school.id(),sn); if(row==null) return;
        long now=Db.now(), stateTs=Math.max(now,Db.num(row,"state_ts")+1); String id=Db.str(row,"id");
        JsonNode capabilities=body.path("capabilities"), metrics=body.path("metrics");
        if(!capabilities.isArray() || capabilities.size()>100 || !metrics.isObject()) throw ApiException.invalid("invalid heartbeat");
        for(var capability:capabilities) if(!capability.isTextual() || !capability.asText().matches("[A-Za-z][A-Za-z0-9_]{0,63}")) throw ApiException.invalid("invalid capability");
        String version=body.path("agentVersion").asText("0.1.0"), protocol=body.path("protocolVersion").asText("0.1");
        if(version.length()>32 || protocol.length()>16) throw ApiException.invalid("invalid version");
        db.update("UPDATE device SET online=TRUE,last_seen_at=?,state_ts=?,agent_version=?,protocol_version=?,capabilities=?,metrics=? WHERE id=?",now,stateTs,version,protocol,json.write(capabilities),json.write(metrics),id);
        enqueueState(id); push.afterCommit("device-state",Map.of("deviceId",id,"online",true));
        if(!Boolean.TRUE.equals(row.get("online"))) dispatch.afterCommit();
        // Redis 仅是快照缓存；失败不回滚事实数据。缓存写入在提交之后执行。
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
            @Override public void afterCommit() { metricsCache.offer(id,json.write(metrics)); }
        });
    }
    @Transactional public void offline(String sn, boolean lwt) {
        var row=db.one("SELECT * FROM device WHERE school_id=? AND sn=? FOR UPDATE",school.id(),sn); if(row==null || !Boolean.TRUE.equals(row.get("online"))) return;
        if(!lwt && Db.num(row,"last_seen_at")>Db.now()-180000) return;
        String id=Db.str(row,"id"); long ts=Math.max(Db.now(),Db.num(row,"state_ts")+1);
        db.update("UPDATE device SET online=FALSE,state_ts=? WHERE id=?",ts,id); enqueueState(id); push.afterCommit("device-state",Map.of("deviceId",id,"online",false));
    }
    public void enqueueState(String id) {
        var row=db.one("SELECT * FROM device WHERE id=?",id);
        Map<String,Object> item=new LinkedHashMap<>(); item.put("schoolCode",school.code()); item.put("sn",Db.str(row,"sn"));
        item.put("online",Boolean.TRUE.equals(row.get("online"))); item.put("lastSeenAt",Db.num(row,"last_seen_at"));
        item.put("agentVersion",Db.str(row,"agent_version")); item.put("protocolVersion",Db.str(row,"protocol_version"));
        item.put("capabilities",json.read(Db.str(row,"capabilities"))); item.put("ts",Db.num(row,"state_ts"));
        JsonNode metrics=json.read(Db.str(row,"metrics")); Map<String,Object> summary=new LinkedHashMap<>();
        for(String field:List.of("storageFreeMB","memoryFreeMB")) if(metrics.path(field).isNumber()) summary.put(field,metrics.get(field));
        item.put("metrics",summary); outbox.enqueue("device-states:batch",List.of(item));
    }
}
