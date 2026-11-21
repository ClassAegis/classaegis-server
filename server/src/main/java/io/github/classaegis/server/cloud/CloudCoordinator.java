package io.github.classaegis.server.cloud;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import io.github.classaegis.server.SpProperties;
import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.auth.SchoolContext;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.common.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import jakarta.annotation.PreDestroy;

/** 凭据/心跳、拉取、ACK、业务上传各自串行，网络请求不持有业务事务。 */
@Service
public class CloudCoordinator {
    private static final Logger LOG=LoggerFactory.getLogger(CloudCoordinator.class);
    private final Db db; private final Json json; private final Secrets secrets; private final SpProperties props;
    private final CloudClient client; private final CloudInbox inbox; private final TransactionTemplate tx; private final SchoolContext school;
    private final AuditService audit;
    private volatile long nextHeartbeat,nextPoll,pollHintHandled,pollRetryAt,pollEarliestAt;
    private int pollAttempts;
    private final AtomicLong pollHints=new AtomicLong();
    private final AtomicBoolean polling=new AtomicBoolean(),acking=new AtomicBoolean(),uploading=new AtomicBoolean(),pollQueued=new AtomicBoolean();
    private final ExecutorService pollWake=Executors.newSingleThreadExecutor(Thread.ofVirtual().name("cloud-poll-wake").factory());
    private final Map<String,String> laneErrors=new ConcurrentHashMap<>();
    public CloudCoordinator(Db db,Json json,Secrets secrets,SpProperties props,CloudClient client,CloudInbox inbox,TransactionTemplate tx,SchoolContext school,AuditService audit) {
        this.db=db; this.json=json; this.secrets=secrets; this.props=props; this.client=client; this.inbox=inbox; this.tx=tx; this.school=school; this.audit=audit;
    }
    private Map<String,Object> binding() { return db.one("SELECT * FROM cloud_binding WHERE id=1"); }
    @Scheduled(initialDelay=10000,fixedDelay=1000,scheduler="cloudScheduler")
    public void controlTick() {
        if(!props.cloud().enabled()) return;
        var b=binding(); if(b==null || Db.num(b,"next_control_at")>Db.now() || Db.str(b,"connection_state").equals("BLOCKED")) return;
        try {
            boolean work=false;
            String base=client.baseUrl();
            if(b.get("base_url")!=null && !base.equals(Db.str(b,"base_url"))) throw new CloudClient.Failure(400,"E_CLOUD_BINDING_MISMATCH",0);
            if(b.get("sp_id")==null) { register(b); b=binding(); work=true; }
            if(Db.num(b,"expires_at")<=Db.now()+60000 || b.get("rotate_request_id")!=null) { rotate(false); work=true; }
            if(Db.now()>=nextHeartbeat) { heartbeat(); nextHeartbeat=Db.now()+Math.max(1000,props.cloud().heartbeatMs()); work=true; }
            if(work) db.update("UPDATE cloud_binding SET connection_state='ONLINE',last_success_at=?,last_error=NULL,control_attempts=0,next_control_at=0 WHERE id=1",Db.now());
        } catch(CloudClient.Failure e) { controlFailure(e); }
        catch(Exception e) { LOG.warn("cloud worker failed ({})",e.getClass().getSimpleName()); controlFailure(new CloudClient.Failure(0,"E_CLOUD_LOCAL_FAILURE",0)); }
    }
    /** 用于无后台调度的契约测试及显式单次运行。 */
    public void tick() { controlTick(); acknowledgeTick(); uploadTick(); pollTick(); acknowledgeTick(); }
    private boolean active() {
        if(!props.cloud().enabled()) return false;
        var b=binding(); return b!=null && b.get("sp_id")!=null && b.get("credentials_cipher")!=null && !"BLOCKED".equals(Db.str(b,"connection_state"));
    }
    @Scheduled(initialDelay=10000,fixedDelay=100,scheduler="cloudAckScheduler")
    public void acknowledgeTick() {
        if(!active() || !acking.compareAndSet(false,true)) return;
        try { acknowledge(); laneErrors.remove("ack"); } catch(CloudClient.Failure e) { laneFailure("ack",e); }
        catch(Exception e) { localFailure("ack",e); }
        finally { acking.set(false); }
    }
    @Scheduled(initialDelay=10000,fixedDelay=250,scheduler="cloudUploadScheduler")
    public void uploadTick() {
        if(!active() || !uploading.compareAndSet(false,true)) return;
        try { upload(); laneErrors.remove("upload"); } catch(CloudClient.Failure e) { laneFailure("upload",e); }
        catch(Exception e) { localFailure("upload",e); }
        finally { uploading.set(false); }
    }
    @Scheduled(initialDelay=10000,fixedDelay=500,scheduler="cloudPollScheduler")
    public void pollTick() {
        if(!active() || !polling.compareAndSet(false,true)) return;
        long hint=pollHints.get();
        try {
            if(Db.now()<pollRetryAt || Db.now()<pollEarliestAt || Db.now()<nextPoll && hint==pollHintHandled) return;
            pollEarliestAt=Db.now()+Math.max(1,props.cloud().pollMinMs());
            var b=binding();
            var page=authorized("GET",path(b,"/commands/pending?afterSeq="+Db.num(b,"after_seq")+"&limit=100"),Db.id(),null);
            inbox.ingest(page); pollHintHandled=hint;
            nextPoll=Db.now()+(page.path("pendingCount").asLong()>0 && !page.path("commands").isEmpty()?props.cloud().pollMinMs():Math.max(props.cloud().pollMinMs(),Math.min(props.cloud().pollMaxMs(),Db.num(binding(),"poll_after_ms"))));
            pollRetryAt=0; pollAttempts=0;
            laneErrors.remove("poll");
        } catch(CloudClient.Failure e) {
            pollHintHandled=hint; pollRetryAt=Db.now()+CloudClient.backoff(pollAttempts++,e.retryAfterMs); nextPoll=pollRetryAt; laneFailure("poll",e);
        } catch(Exception e) {
            pollRetryAt=Db.now()+CloudClient.backoff(pollAttempts++,0); nextPoll=pollRetryAt; localFailure("poll",e);
        } finally { polling.set(false); if(pollHints.get()!=hint) queuePoll(); }
    }
    public void requestPoll() { pollHints.incrementAndGet(); queuePoll(); }
    private void queuePoll() {
        if(!pollQueued.compareAndSet(false,true)) return;
        try { pollWake.execute(()->{ pollQueued.set(false); pollTick(); }); }
        catch(RejectedExecutionException e) { pollQueued.set(false); }
    }
    private void laneFailure(String lane,CloudClient.Failure error) {
        laneErrors.put(lane,error.code);
        if(error.status==401 || error.status==403 || error.code.equals("E_VERSION_UNSUPPORTED")) controlFailure(error);
    }
    private void localFailure(String lane,Exception error) {
        laneErrors.put(lane,"E_CLOUD_LOCAL_FAILURE");
        LOG.warn("Cloud {} lane failed ({})",lane,error.getClass().getSimpleName());
    }
    @PreDestroy public void close() { pollWake.shutdownNow(); }
    private synchronized void register(Map<String,Object> b) {
        if(b.get("register_body_cipher")==null) {
            if(props.cloud().enrollmentCode()==null || props.cloud().enrollmentCode().isBlank()) throw new CloudClient.Failure(400,"E_ENROLLMENT_REQUIRED",0);
            String body=json.write(Map.of("enrollmentCode",props.cloud().enrollmentCode(),"schoolCode",school.code(),"spName",school.code()+"-main","spVersion","0.1.0","protocolVersion","0.2","capabilities",List.of("device_state","command_relay"),"installationId",Db.str(b,"installation_id")));
            db.update("UPDATE cloud_binding SET base_url=?,register_body_cipher=? WHERE id=1",client.baseUrl(),secrets.encrypt(body)); b=binding();
        }
        JsonNode response=client.request("POST","/sps/register",null,null,Db.str(b,"register_request_id"),secrets.decrypt(Db.str(b,"register_body_cipher")));
        for(String field:List.of("tenantId","schoolId","spId","accessToken","refreshToken")) if(response.path(field).asText().isBlank()) throw new CloudClient.Failure(502,"E_CLOUD_RESPONSE_INVALID",0);
        if(response.path("spId").asText().length()>128 || !response.path("spId").asText().matches("[A-Za-z0-9_-]+")) throw new CloudClient.Failure(502,"E_CLOUD_RESPONSE_INVALID",0);
        validateTokens(response);
        db.update("UPDATE cloud_binding SET tenant_id=?,school_id=?,sp_id=?,credentials_cipher=?,expires_at=?,connection_state='ONLINE' WHERE id=1",response.path("tenantId").asText(),response.path("schoolId").asText(),response.path("spId").asText(),secrets.encrypt(json.write(response)),response.path("expiresAt").longValue());
    }
    private void validateTokens(JsonNode response) {
        if(response.path("accessToken").asText().isBlank() || response.path("refreshToken").asText().isBlank() || response.path("expiresAt").asLong()<=Db.now()) throw new CloudClient.Failure(502,"E_CLOUD_RESPONSE_INVALID",0);
    }
    private synchronized void rotate(boolean forced) {
        var b=binding();
        if(!forced && b.get("rotate_request_id")==null && Db.num(b,"expires_at")>Db.now()+60000) return;
        if(b.get("rotate_request_id")==null) {
            var credentials=json.read(secrets.decrypt(Db.str(b,"credentials_cipher")));
            db.update("UPDATE cloud_binding SET rotate_request_id=?,rotate_body_cipher=? WHERE id=1",Db.id(),secrets.encrypt(json.write(Map.of("refreshToken",credentials.path("refreshToken").asText())))); b=binding();
        }
        String body=secrets.decrypt(Db.str(b,"rotate_body_cipher"));
        JsonNode response=client.request("POST",path(b,"/token/rotate"),Db.str(b,"sp_id"),null,Db.str(b,"rotate_request_id"),body);
        validateTokens(response);
        db.update("UPDATE cloud_binding SET credentials_cipher=?,expires_at=?,rotate_request_id=NULL,rotate_body_cipher=NULL WHERE id=1",secrets.encrypt(json.write(response)),response.path("expiresAt").longValue());
    }
    private JsonNode authorized(String method,String path,String requestId,String body) {
        var b=binding(); String token=json.read(secrets.decrypt(Db.str(b,"credentials_cipher"))).path("accessToken").asText();
        try { return client.request(method,path,Db.str(b,"sp_id"),token,requestId,body); }
        catch(CloudClient.Failure e) {
            if(e.status!=401) throw e;
            synchronized(this) {
                var current=binding();
                String currentToken=json.read(secrets.decrypt(Db.str(current,"credentials_cipher"))).path("accessToken").asText();
                if(currentToken.equals(token)) rotate(true);
                b=binding(); token=json.read(secrets.decrypt(Db.str(b,"credentials_cipher"))).path("accessToken").asText();
            }
            return client.request(method,path,Db.str(b,"sp_id"),token,requestId,body);
        }
    }
    private String path(Map<String,Object> b,String suffix) { return "/sps/"+Db.str(b,"sp_id")+suffix; }
    private void heartbeat() {
        // 心跳拥有独立持久化请求，不被历史业务上传阻塞。
        tx.executeWithoutResult(s -> {
            if(db.count("SELECT COUNT(*) FROM cloud_heartbeat WHERE id=1")>0) return;
            String id=Db.id(); String body=json.write(Map.of("spVersion","0.1.0","protocolVersion","0.2","status","ONLINE","deviceCount",db.count("SELECT COUNT(*) FROM device"),"onlineCount",db.count("SELECT COUNT(*) FROM device WHERE online=TRUE"),"queueDepth",db.count("SELECT COUNT(*) FROM cloud_outbox WHERE state='READY'"),"capabilities",List.of("device_state","command_relay"),"ts",Db.now()));
            db.update("INSERT INTO cloud_heartbeat(id,request_id,body,created_at) VALUES(1,?,?,?)",id,body,Db.now());
        });
        var row=db.one("SELECT * FROM cloud_heartbeat WHERE id=1");
        var response=authorized("POST",path(binding(),"/heartbeat"),Db.str(row,"request_id"),Db.str(row,"body"));
        applyHeartbeat(response);
        db.update("DELETE FROM cloud_heartbeat WHERE id=1 AND request_id=?",row.get("request_id"));
    }
    private void applyHeartbeat(JsonNode response) {
        if(response.has("requiredProtocolVersion") && !"0.2".equals(response.path("requiredProtocolVersion").asText())) throw new CloudClient.Failure(409,"E_VERSION_UNSUPPORTED",0);
        if(response.hasNonNull("minSpVersion") && !supportsVersion(response.path("minSpVersion").asText())) throw new CloudClient.Failure(409,"E_VERSION_UNSUPPORTED",0);
        long poll=response.path("commandsPollAfterMs").asLong(props.cloud().pollMs());
        db.update("UPDATE cloud_binding SET poll_after_ms=?,notifications_supported=? WHERE id=1",Math.max(props.cloud().pollMinMs(),Math.min(props.cloud().pollMaxMs(),poll)),response.path("commandsNotifySupported").asBoolean(false));
    }
    private void acknowledge() {
        for(var row:db.list("SELECT * FROM cloud_inbox WHERE state='RECEIVED' ORDER BY seq LIMIT 100")) {
            if(Db.num(row,"next_attempt_at")>Db.now()) break;
            String id=Db.str(row,"command_id");
            try {
                authorized("POST",path(binding(),"/commands/ack"),Db.str(row,"ack_request_id"),Db.str(row,"ack_body")); inbox.confirmed(id);
            } catch(CloudClient.Failure e) {
                boolean retry=e.retryable() || e.status==401 || e.status==403;
                db.update("UPDATE cloud_inbox SET attempts=attempts+1,next_attempt_at=?,state=? WHERE command_id=?",Db.now()+CloudClient.backoff((int)Db.num(row,"attempts"),e.retryAfterMs),retry?"RECEIVED":"ISOLATED",id);
                if(!retry) {
                    db.update("UPDATE cloud_inbox SET reason=? WHERE command_id=?",e.code,id);
                    var targetId=row.get("target_id");
                    if(targetId!=null) tx.executeWithoutResult(s -> {
                        db.update("UPDATE command_target SET status='FAILED',finished_at=?,error=? WHERE id=? AND dispatch_allowed=FALSE",Db.now(),json.write(Map.of("code",e.code)),targetId);
                        audit.record("cloud","COMMAND_ACK_REJECTED",targetId.toString(),e.code);
                    });
                }
                if(e.retryable() || e.status==401 || e.status==403) throw e;
                break;
            }
        }
    }
    private void upload() {
        for(int i=0;i<10;i++) {
            var row=db.one("SELECT * FROM cloud_outbox WHERE state='READY' ORDER BY id LIMIT 1");
            if(row==null || Db.num(row,"next_attempt_at")>Db.now()) return;
            String kind=Db.str(row,"kind"), body=Db.str(row,"body"); long id=Db.num(row,"id");
            // schoolId 只能在注册成功后绑定，并在首次发送前持久化；之后固定不变。
            if(kind.equals("device-states:batch") && Db.num(row,"attempts")==0) {
                ObjectNode payload=(ObjectNode)json.read(body);
                for(var item:payload.path("items")) ((ObjectNode)item).put("schoolId",Db.str(binding(),"school_id"));
                body=json.write(payload); db.update("UPDATE cloud_outbox SET body=? WHERE id=?",body,id);
            }
            try {
                var response=authorized("POST",path(binding(),"/"+kind),Db.str(row,"request_id"),body);
                if(kind.equals("heartbeat")) {
                    applyHeartbeat(response); // 兼容升级前保留的心跳队列。
                } else if(!response.path("accepted").isBoolean() || !response.path("accepted").booleanValue()) {
                    // 只有契约明确确认整批持久化后才能清理发送记录。
                    throw new CloudClient.Failure(502,"E_CLOUD_RESPONSE_INVALID",0);
                }
                db.update("DELETE FROM cloud_outbox WHERE id=?",id);
            } catch(CloudClient.Failure e) {
                db.update("UPDATE cloud_outbox SET attempts=attempts+1,state=?,next_attempt_at=?,last_error=? WHERE id=?",(e.retryable() || e.status==401 || e.status==403)?"READY":"ISOLATED",Db.now()+CloudClient.backoff((int)Db.num(row,"attempts"),e.retryAfterMs),e.code,id);
                if(e.status==401 || e.status==403 || e.code.equals("E_VERSION_UNSUPPORTED")) throw e;
                if(e.retryable()) throw e;
            }
        }
    }
    static boolean supportsVersion(String minimum) {
        if(!minimum.matches("\\d{1,5}\\.\\d{1,5}\\.\\d{1,5}")) return false;
        String[] parts=minimum.split("\\."); int[] current={0,1,0};
        for(int i=0;i<3;i++) { int wanted=Integer.parseInt(parts[i]); if(current[i]!=wanted) return current[i]>wanted; }
        return true;
    }
    private void controlFailure(CloudClient.Failure e) {
        var b=binding(); if(b==null) return;
        db.update("UPDATE cloud_binding SET connection_state=?,last_error=?,control_attempts=control_attempts+1,next_control_at=? WHERE id=1",e.retryable()?"OFFLINE":"BLOCKED",e.code,Db.now()+CloudClient.backoff((int)Db.num(b,"control_attempts"),e.retryAfterMs));
    }
    public Map<String,Object> status() {
        var b=binding(); Map<String,Object> status=new LinkedHashMap<>(); status.put("enabled",props.cloud().enabled());
        for(String field:List.of("installation_id","tenant_id","school_id","sp_id","after_seq","last_success_at","last_error","connection_state")) status.put(field,b==null?null:b.get(field));
        status.put("queueDepth",db.count("SELECT COUNT(*) FROM cloud_outbox WHERE state='READY'"));
        status.put("oldestCreatedAt",db.one("SELECT MIN(created_at) AS oldest FROM cloud_outbox WHERE state='READY'").get("oldest"));
        status.put("isolatedCount",db.count("SELECT COUNT(*) FROM cloud_outbox WHERE state='ISOLATED'")+db.count("SELECT COUNT(*) FROM cloud_inbox WHERE state='ISOLATED'"));
        status.put("lanes",Map.copyOf(laneErrors));
        return status;
    }
}
