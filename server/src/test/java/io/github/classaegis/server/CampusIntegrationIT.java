package io.github.classaegis.server;

import tools.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import io.github.classaegis.server.auth.*;
import io.github.classaegis.server.cloud.*;
import io.github.classaegis.server.command.CommandService;
import io.github.classaegis.server.common.*;
import io.github.classaegis.server.device.DeviceService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.springframework.context.ApplicationListener;
import org.springframework.context.support.AbstractApplicationContext;
import io.github.classaegis.server.command.CommandDispatcher;
import io.github.classaegis.server.command.DispatchSignal;
import io.github.classaegis.server.mqtt.MqttGateway;
import static org.mockito.Mockito.*;
import static org.awaitility.Awaitility.await;
import java.time.Duration;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 必须提供真实 MySQL URL；不使用 H2 替代 MySQL 事务/约束语义。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("lean")
@EnabledIfEnvironmentVariable(named="SP_TEST_DB_URL",matches=".+")
class CampusIntegrationIT {
    static HttpServer cloudServer;
    static final AtomicReference<java.util.function.BiFunction<String,String,Reply>> handler=new AtomicReference<>();
    static final ThreadLocal<Map<String,String>> headers=ThreadLocal.withInitial(Map::of);
    static final ExecutorService cloudThreads=Executors.newVirtualThreadPerTaskExecutor();
    record Reply(int status,String body) {}
    static final Path keys;
    static {
        try {
            keys=Files.createTempDirectory("sp-integration-keys-");
            for(String name:List.of("master","jwt","broker")) {
                byte[] bytes=new byte[32]; new java.security.SecureRandom().nextBytes(bytes);
                Files.writeString(keys.resolve(name+".key"),Base64.getEncoder().encodeToString(bytes));
            }
            cloudServer=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            cloudServer.createContext("/",e->{
                try {
                    String path=e.getRequestURI().getPath(), body=new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
                    headers.set(Map.of("requestId",e.getRequestHeaders().getFirst("X-Ocm-Request-Id"),"path",path,"authorization",Objects.toString(e.getRequestHeaders().getFirst("Authorization"),"")));
                    Reply reply=handler.get().apply(path,body); byte[] data=reply.body().getBytes(StandardCharsets.UTF_8);
                    e.sendResponseHeaders(reply.status(),data.length); e.getResponseBody().write(data);
                } finally { e.close(); }
            }); cloudServer.setExecutor(cloudThreads); cloudServer.start();
            Runtime.getRuntime().addShutdownHook(new Thread(()->{
                cloudServer.stop(0); cloudThreads.shutdownNow();
                try { for(String name:List.of("master","jwt","broker")) Files.deleteIfExists(keys.resolve(name+".key")); Files.deleteIfExists(keys); } catch(Exception ignored) {}
            }));
        } catch(Exception e) { throw new ExceptionInInitializerError(e); }
    }
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",()->System.getenv("SP_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv().getOrDefault("SP_TEST_DB_USER","root"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("SP_TEST_DB_PASSWORD",""));
        r.add("sp.master-key-file",()->keys.resolve("master.key").toString()); r.add("sp.jwt-key-file",()->keys.resolve("jwt.key").toString()); r.add("sp.broker-secret-file",()->keys.resolve("broker.key").toString());
        r.add("sp.scheduling-enabled",()->false); r.add("sp.mqtt.enabled",()->false);
        r.add("sp.operations.jobs-enabled",()->false);
        r.add("sp.cloud.enabled",()->true); r.add("sp.cloud.enrollment-code",()->"test-enrollment");
        r.add("sp.cloud.base-url",()->"http://127.0.0.1:"+cloudServer.getAddress().getPort()+"/api/cloud/v1"); r.add("sp.cloud.allow-http-for-tests",()->true);
    }
    @Autowired Db db; @Autowired Json json; @Autowired DeviceService devices; @Autowired CommandService commands;
    @Autowired CloudInbox inbox; @Autowired CloudCoordinator cloud; @Autowired SchoolContext school;
    @Autowired Secrets secrets; @Autowired PasswordEncoder passwords; @Autowired MockMvc mvc;
    @Autowired CloudClient client; @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    @Autowired io.github.classaegis.server.audit.AuditService audit; @Autowired SpProperties props;
    @Autowired AbstractApplicationContext context;
    @Test void leanProfileHasNoRedisClientAndKeepsCloudAndDeviceServices() {
        assertThat(context.getBeansOfType(org.springframework.data.redis.connection.RedisConnectionFactory.class)).isEmpty();
        assertThat(context.getEnvironment().getProperty("spring.datasource.hikari.maximum-pool-size",Integer.class)).isEqualTo(8);
        assertThat(context.getEnvironment().getProperty("sp.cache.enabled",Boolean.class)).isFalse();
        assertThat(devices).isNotNull(); assertThat(commands).isNotNull(); assertThat(props.cloud().enabled()).isTrue();
    }
    @BeforeEach void reset() {
        for(String table:List.of("automation_run","automation_rule","resource_cache_chunk","resource_cache_file","resource_cache_settings","feature_policy_revision","device_asset_event","listening_audio_chunk","listening_audio","batch_approval","control_schedule_run","preflight_run","work_order_photo","work_order_event","work_order","school_calendar","feature_asset","feature_exit_request","feature_profile","feature_grant","feature_teacher","feature_alert","feature_risk_review","feature_inventory","feature_report","feature_request","feature_policy","health_issue_event","health_issue","control_schedule","timetable_room","timetable_plan","device_asset","local_backup","storage_policy","notification_event","notification_delivery","campus_notification","notification_template","configuration_preview","device_configuration","diagnostic_report","diagnostic_request","cloud_heartbeat","cloud_inbox","command_receipt","command_delivery","command_target","command_task","activation_code","device_credential","device","audit_log","cloud_outbox","sys_user")) db.update("DELETE FROM "+table);
        db.update("DELETE FROM campus_place WHERE kind='ROOM'");db.update("DELETE FROM campus_place WHERE kind='FLOOR'");db.update("DELETE FROM campus_place WHERE kind='BUILDING'");
        db.update("UPDATE cloud_binding SET base_url=NULL,register_body_cipher=NULL,tenant_id=NULL,school_id=NULL,sp_id=NULL,credentials_cipher=NULL,expires_at=NULL,rotate_request_id=NULL,rotate_body_cipher=NULL,after_seq=0,next_control_at=0,control_attempts=0,connection_state='UNREGISTERED',last_error=NULL,notifications_supported=FALSE WHERE id=1");
        db.update("INSERT INTO sys_user(id,school_id,username,password_hash,display_name,role,created_at) VALUES(?,?,?,?,?,'ADMIN',?)","test-admin",school.id(),"admin",passwords.encode("integration-password"),"Admin",Db.now());
        handler.set((p,b)->new Reply(200,p.endsWith("/commands/pending")?"{\"commands\":[],\"nextSeq\":0,\"pendingCount\":0}":"{\"accepted\":true}"));
    }
    Map<String,Object> activate(String sn) {
        String code=devices.activationCode("test-admin",10).get("activationCode").toString();
        return devices.activate("demo",sn,code,"0.1","0.1.0");
    }
    String deviceId(String sn) { return Db.str(db.one("SELECT id FROM device WHERE sn=?",sn),"id"); }
    JsonNode receipt(String msg,String status,long ts) { return json.read(json.write(Map.of("msgId",msg,"status",status,"result",Map.of("scannedFiles",120),"ts",ts))); }
    @Test void migrationsAndActivationCodeAreAtomicUnderConcurrency() throws Exception {
        assertThat(db.count("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='cloud_outbox'")).isEqualTo(1);
        String code=devices.activationCode("test-admin",10).get("activationCode").toString();
        var start=new CountDownLatch(1); var pool=Executors.newFixedThreadPool(2);
        try {
            var tasks=new ArrayList<Future<Boolean>>();
            for(int i=0;i<2;i++) { final String sn="RACE-"+i; tasks.add(pool.submit(()->{ start.await(); try { devices.activate("demo",sn,code,"0.1","0.1.0"); return true; } catch(ApiException e) { return false; } })); }
            start.countDown(); int accepted=0; for(var task:tasks) if(task.get(10,TimeUnit.SECONDS)) accepted++;
            assertThat(accepted).isEqualTo(1); assertThat(db.count("SELECT COUNT(*) FROM device")).isEqualTo(1);
            assertThat(db.count("SELECT COUNT(*) FROM activation_code WHERE used_at IS NOT NULL")).isEqualTo(1);
        } finally { pool.shutdownNow(); }
    }
    @Test void sharedCommandSurvivesDuplicateChannelsAndLateReceipts() {
        activate("PC-1"); String id=deviceId("PC-1");
        var task=commands.create(List.of(id),"DEVICE_INFO",json.read("{}"),Db.now()+600000,"test-admin",null,null,true);
        var pending=commands.pending(id,0,100); assertThat((List<?>)pending.get("commands")).hasSize(1);
        var target=db.one("SELECT * FROM command_target WHERE task_id=?",task.get("taskId")); String msg=Db.str(target,"msg_id");
        String wire=Db.str(target,"wire"); assertThat(json.read(wire).path("msgId").asText()).isEqualTo(msg);
        long now=Db.now(); commands.receipt("PC-1",receipt(msg,"EXECUTING",now)); commands.receipt("PC-1",receipt(msg,"SUCCESS",now+1));
        commands.receipt("PC-1",receipt(msg,"SUCCESS",now+1)); commands.receipt("PC-1",receipt(msg,"PROGRESS",now+2));
        assertThat(Db.str(db.one("SELECT status FROM command_target WHERE id=?",target.get("id")),"status")).isEqualTo("SUCCESS");
        assertThat(db.count("SELECT COUNT(*) FROM command_receipt")).isEqualTo(3);
        assertThat((List<?>)commands.pending(id,0,100).get("commands")).isEmpty();
        assertThat(db.count("SELECT COUNT(*) FROM cloud_outbox WHERE kind='command-results:batch'")).isZero();
    }
    @Test void rotationIsRecoverableAndPreservesSignedBacklog() {
        var credentials=activate("PC-1"); String token=credentials.get("mqttToken").toString();
        var first=devices.rotate("PC-1",token); var retry=devices.rotate("PC-1",token);
        assertThat(first).isEqualTo(retry); assertThat(first.path("deviceSecret").asText()).isEqualTo(credentials.get("deviceSecret"));
        assertThat(devices.authenticate("PC-1",token)).isNotNull(); assertThat(devices.authenticate("PC-1",first.path("mqttToken").asText())).isNotNull();
        assertThatThrownBy(()->devices.authenticate("OTHER",token)).isInstanceOf(ApiException.class);
    }
    @Test void acceptsActualCoreCommandCapabilitiesAndMonotonicState() {
        activate("PC-1");
        JsonNode heartbeat=json.read("{\"sn\":\"PC-1\",\"agentVersion\":\"0.1.0\",\"protocolVersion\":\"0.1\",\"capabilities\":[\"DEVICE_INFO\",\"AV_SCAN\",\"media\"],\"metrics\":{\"memoryAllocMB\":123,\"storageFreeMB\":8192},\"ts\":1}");
        devices.heartbeat("PC-1",heartbeat);
        var first=db.one("SELECT * FROM device WHERE sn='PC-1'");
        assertThat(first.get("online")).isEqualTo(true);
        devices.heartbeat("PC-1",heartbeat); var second=db.one("SELECT * FROM device WHERE sn='PC-1'");
        assertThat(Db.num(second,"state_ts")).isGreaterThan(Db.num(first,"state_ts"));
        var state=db.one("SELECT body FROM cloud_outbox WHERE kind='device-states:batch' ORDER BY id DESC LIMIT 1");
        assertThat(json.read(Db.str(state,"body")).path("items").get(0).path("metrics").has("memoryFreeMB")).isFalse();
    }
    JsonNode cloudCommand(String commandId,long seq) {
        return json.read(json.write(Map.of("commandId",commandId,"seq",seq,"schoolId","cloud-school","sn","PC-1","msgId",Db.id(),"type","DEVICE_INFO","payload",Map.of(),"ts",Db.now(),"expiresAt",Db.now()+600000)));
    }
    JsonNode page(JsonNode command) { return json.mapper.createObjectNode().set("commands",json.mapper.createArrayNode().add(command)).deepCopy(); }
    @Test void cloudInboxConfirmsBeforeDispatchAndReplayDoesNotDuplicate() {
        activate("PC-1"); db.update("UPDATE cloud_binding SET school_id='cloud-school',sp_id='sp-1' WHERE id=1");
        String commandId=Db.id(); JsonNode c=cloudCommand(commandId,1);
        JsonNode p=json.read("{\"commands\":["+c+"],\"nextSeq\":1,\"pendingCount\":0}"); inbox.ingest(p);
        assertThat((List<?>)commands.pending(deviceId("PC-1"),0,100).get("commands")).isEmpty();
        assertThat(db.count("SELECT after_seq FROM cloud_binding WHERE id=1")).isEqualTo(1);
        db.update("UPDATE cloud_binding SET after_seq=0 WHERE id=1"); inbox.ingest(p);
        assertThat(db.count("SELECT COUNT(*) FROM command_task")).isEqualTo(1);
        inbox.confirmed(commandId); inbox.confirmed(commandId);
        assertThat((List<?>)commands.pending(deviceId("PC-1"),0,100).get("commands")).hasSize(1);
        var target=db.one("SELECT * FROM command_target WHERE cloud_command_id=?",commandId);
        commands.receipt("PC-1",receipt(Db.str(target,"msg_id"),"SUCCESS",Db.now()));
        assertThat(db.count("SELECT COUNT(*) FROM cloud_outbox WHERE kind='command-results:batch'")).isEqualTo(1);
    }
    @Test void malformedCloudPageRollsBackCommandsAndCursorTogether() {
        activate("PC-1"); db.update("UPDATE cloud_binding SET school_id='cloud-school',sp_id='sp-1' WHERE id=1");
        JsonNode c=cloudCommand(Db.id(),1);
        assertThatThrownBy(()->inbox.ingest(json.read("{\"commands\":["+c+","+c+"],\"nextSeq\":1}"))).isInstanceOf(CloudClient.Failure.class);
        assertThat(db.count("SELECT COUNT(*) FROM command_task")).isZero(); assertThat(db.count("SELECT COUNT(*) FROM cloud_inbox")).isZero();
        assertThat(db.count("SELECT after_seq FROM cloud_binding WHERE id=1")).isZero();
    }
    @Test void authorizationDomainsAndBrokerTopicsAreIsolated() throws Exception {
        var credentials=activate("PC-1"); String token=credentials.get("mqttToken").toString();
        mvc.perform(get("/api/v1/devices").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/devices/OTHER/pending-commands").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/devices/PC-1/pending-commands").header("Authorization","Bearer "+token)).andExpect(status().isOk()).andExpect(header().exists("X-Ocm-Server-Time"));
        String admin=json.read(mvc.perform(post("/api/v1/auth/login").contentType("application/json").content("{\"username\":\"admin\",\"password\":\"integration-password\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("accessToken").asText();
        mvc.perform(get("/api/v1/devices/PC-1/pending-commands").header("Authorization","Bearer "+admin)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/admin/users").header("Authorization","Bearer "+admin).contentType("application/json").content("{\"username\":\"auditor\",\"password\":\"auditor-password\",\"role\":\"AUDITOR\"}")).andExpect(status().isOk());
        String auditor=json.read(mvc.perform(post("/api/v1/auth/login").contentType("application/json").content("{\"username\":\"auditor\",\"password\":\"auditor-password\"}")).andReturn().getResponse().getContentAsString()).path("accessToken").asText();
        mvc.perform(post("/api/v1/commands").header("Authorization","Bearer "+auditor).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        for(String topic:List.of("classaegis/demo/OTHER/cmd/down","classaegis/other/PC-1/cmd/down","classaegis/demo/PC-1/+/cmd/down"))
            mvc.perform(post("/internal/mqtt/authorize").header("X-Sp-Broker-Key",secrets.brokerKey()).contentType("application/json").content(json.write(Map.of("username","PC-1","action","subscribe","topic",topic)))).andExpect(jsonPath("$.result").value("deny"));
        mvc.perform(post("/internal/mqtt/authorize").header("X-Sp-Broker-Key",secrets.brokerKey()).contentType("application/json").content("{\"username\":\"PC-1\",\"action\":\"subscribe\",\"topic\":\"classaegis/demo/PC-1/cmd/down\"}")).andExpect(jsonPath("$.result").value("allow"));
        mvc.perform(post("/internal/mqtt/authenticate").contentType("application/json").content("{\"username\":\"server\",\"password\":\"bad\"}")).andExpect(jsonPath("$.result").value("deny"));
    }
    @Test void managementBackendProvidesDashboardFiltersGroupsAndUserLifecycle() throws Exception {
        String admin=json.read(mvc.perform(post("/api/v1/auth/login").contentType("application/json").content("{\"username\":\"admin\",\"password\":\"integration-password\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("accessToken").asText();
        activate("PC-1");
        var summary=json.read(mvc.perform(get("/api/v1/dashboard/summary").header("Authorization","Bearer "+admin)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(summary.path("devices").path("total").asLong()).isEqualTo(1);
        var task=commands.create(List.of(deviceId("PC-1")),"DEVICE_INFO",json.read("{}"),Db.now()+600000,"admin",null,null,false);
        var commandList=json.read(mvc.perform(get("/api/v1/commands").header("Authorization","Bearer "+admin)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(commandList.get(0).path("id").asText()).isEqualTo(task.get("taskId"));
        assertThat(commandList.get(0).path("target_count").asLong()).isEqualTo(1);
        assertThat(commandList.get(0).path("status").asText()).isEqualTo("PENDING");
        var group=json.read(mvc.perform(post("/api/v1/device-groups").header("Authorization","Bearer "+admin).contentType("application/json").content("{\"name\":\"Classroom A\",\"sort\":1}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String groupId=group.path("id").asText(); assertThat(groupId).isNotBlank();
        mvc.perform(put("/api/v1/device-groups/devices/"+deviceId("PC-1")).header("Authorization","Bearer "+admin).contentType("application/json").content(json.write(Map.of("groupId",groupId)))).andExpect(status().isOk());
        var filtered=json.read(mvc.perform(get("/api/v1/devices?groupId="+groupId+"&q=PC-1").header("Authorization","Bearer "+admin)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(filtered.isArray()).isTrue(); assertThat(filtered.size()).isEqualTo(1); assertThat(filtered.get(0).path("sn").asText()).isEqualTo("PC-1");
        mvc.perform(post("/api/v1/admin/users").header("Authorization","Bearer "+admin).contentType("application/json").content("{\"username\":\"operator1\",\"password\":\"operator-password\",\"role\":\"OPERATOR\"}")).andExpect(status().isOk());
        String operatorId=Db.str(db.one("SELECT id FROM sys_user WHERE username='operator1'"),"id");
        mvc.perform(patch("/api/v1/admin/users/"+operatorId).header("Authorization","Bearer "+admin).contentType("application/json").content("{\"displayName\":\"值班运维\",\"enabled\":false}")).andExpect(status().isOk());
        assertThat(db.one("SELECT enabled,display_name FROM sys_user WHERE id=?",operatorId).get("enabled")).isEqualTo(false);
        mvc.perform(delete("/api/v1/device-groups/"+groupId).header("Authorization","Bearer "+admin)).andExpect(status().isConflict());
        mvc.perform(put("/api/v1/device-groups/devices/"+deviceId("PC-1")).header("Authorization","Bearer "+admin).contentType("application/json").content("{}" )).andExpect(status().isOk());
        mvc.perform(delete("/api/v1/device-groups/"+groupId).header("Authorization","Bearer "+admin)).andExpect(status().isOk());
    }
    @Test void managementConsoleStaticEntryIsPublic() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("index.html"));
        assertThat(mvc.perform(get("/index.html")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("课佑校园管理台");
    }
    @Test void registerAndRotateRecoverWithSameRequestAfterResponseFailure() {
        var registerCalls=new AtomicInteger(); var rotateCalls=new AtomicInteger(); var registerIds=new ArrayList<String>(); var rotateIds=new ArrayList<String>();
        handler.set((path,body)->{
            if(path.endsWith("/sps/register")) {
                registerIds.add(headers.get().get("requestId"));
                if(registerCalls.getAndIncrement()==0) return new Reply(503,"{\"code\":\"E_SERVER_UNAVAILABLE\"}");
                return new Reply(200,json.write(Map.of("tenantId","tenant","schoolId","cloud-school","spId","sp-1","accessToken","access-1","refreshToken","refresh-1","expiresAt",Db.now()+3600000)));
            }
            if(path.endsWith("/token/rotate")) {
                rotateIds.add(headers.get().get("requestId"));
                if(rotateCalls.getAndIncrement()==0) return new Reply(503,"{\"code\":\"E_SERVER_UNAVAILABLE\"}");
                return new Reply(200,json.write(Map.of("accessToken","access-2","refreshToken","refresh-2","expiresAt",Db.now()+3600000)));
            }
            if(path.endsWith("/commands/pending")) return new Reply(200,"{\"commands\":[],\"nextSeq\":0,\"pendingCount\":0}");
            return new Reply(200,"{\"accepted\":true}");
        });
        activate("PC-1"); cloud.tick();
        assertThat(Db.str(db.one("SELECT * FROM cloud_binding WHERE id=1"),"connection_state")).isEqualTo("OFFLINE");
        assertThat(commands.create(List.of(deviceId("PC-1")),"DEVICE_INFO",json.read("{}"),Db.now()+600000,"test-admin",null,null,true)).containsKey("taskId");
        db.update("UPDATE cloud_binding SET next_control_at=0 WHERE id=1"); cloud.tick();
        assertThat(registerIds).hasSize(2); assertThat(new HashSet<>(registerIds)).hasSize(1);
        assertThat(Db.str(db.one("SELECT * FROM cloud_binding WHERE id=1"),"sp_id")).isEqualTo("sp-1");
        db.update("UPDATE cloud_binding SET expires_at=0 WHERE id=1"); cloud.tick();
        assertThat(db.one("SELECT rotate_request_id FROM cloud_binding WHERE id=1").get("rotate_request_id")).isNotNull();
        db.update("UPDATE cloud_binding SET next_control_at=0 WHERE id=1"); cloud.tick();
        assertThat(rotateIds).hasSize(2); assertThat(new HashSet<>(rotateIds)).hasSize(1);
        assertThat(db.one("SELECT rotate_request_id FROM cloud_binding WHERE id=1").get("rotate_request_id")).isNull();
    }
    @Test void outboxReplaysAfterWorkerRestartAndIsolatesPermanentFailures() {
        activate("PC-1");
        db.update("UPDATE cloud_binding SET school_id='cloud-school',sp_id='sp-1',base_url=?,credentials_cipher=?,expires_at=?,connection_state='ONLINE' WHERE id=1",client.baseUrl(),secrets.encrypt(json.write(Map.of("accessToken","access","refreshToken","refresh"))),Db.now()+3600000);
        String commandId=Db.id(); JsonNode c=cloudCommand(commandId,1);
        inbox.ingest(json.read("{\"commands\":["+c+"],\"nextSeq\":1}")); inbox.confirmed(commandId);
        var target=db.one("SELECT * FROM command_target WHERE cloud_command_id=?",commandId);
        commands.receipt("PC-1",receipt(Db.str(target,"msg_id"),"SUCCESS",Db.now()));
        var requests=new ArrayList<String>(); var bodies=new ArrayList<String>(); var attempts=new AtomicInteger();
        handler.set((path,body)->{
            if(path.endsWith("/command-results:batch")) {
                requests.add(headers.get().get("requestId")); bodies.add(body);
                if(attempts.getAndIncrement()==0) return new Reply(503,"{\"code\":\"E_SERVER_UNAVAILABLE\"}");
            }
            if(path.endsWith("/audit-events:batch")) return new Reply(400,"{\"code\":\"E_INVALID_PAYLOAD\"}");
            if(path.endsWith("/commands/pending")) return new Reply(200,"{\"commands\":[],\"nextSeq\":1}");
            return new Reply(200,"{\"accepted\":true}");
        });
        var first=new CloudCoordinator(db,json,secrets,props,client,inbox,tx,school,audit); first.tick();
        assertThat(db.count("SELECT COUNT(*) FROM cloud_outbox WHERE kind='command-results:batch' AND state='READY'")).isEqualTo(1);
        assertThat(db.count("SELECT COUNT(*) FROM cloud_outbox WHERE state='ISOLATED'")).isGreaterThan(0);
        commands.create(List.of(deviceId("PC-1")),"DEVICE_INFO",json.read("{}"),Db.now()+600000,"test-admin",null,null,true);
        db.update("UPDATE cloud_binding SET next_control_at=0 WHERE id=1"); db.update("UPDATE cloud_outbox SET next_attempt_at=0");
        var restarted=new CloudCoordinator(db,json,secrets,props,client,inbox,tx,school,audit); restarted.tick();
        assertThat(requests).hasSize(2); assertThat(new HashSet<>(requests)).hasSize(1); assertThat(new HashSet<>(bodies)).hasSize(1);
        assertThat(db.count("SELECT COUNT(*) FROM cloud_outbox WHERE kind='command-results:batch'")).isZero();
        assertThat(db.count("SELECT COUNT(*) FROM command_receipt")).isEqualTo(1);
    }
    @Test void expiredUnclaimedAndExecutingTimeoutHaveDifferentLocalStates() {
        activate("PC-1"); String id=deviceId("PC-1");
        var queued=commands.create(List.of(id),"DEVICE_INFO",json.read("{}"),Db.now()+600000,"test-admin",null,null,true);
        String queuedId=Db.str(db.one("SELECT id FROM command_target WHERE task_id=?",queued.get("taskId")),"id");
        db.update("UPDATE command_task SET expires_at=? WHERE id=?",Db.now()-1,queued.get("taskId")); commands.expire(queuedId);
        assertThat(Db.str(db.one("SELECT status FROM command_target WHERE id=?",queuedId),"status")).isEqualTo("EXPIRED");
        var running=commands.create(List.of(id),"DEVICE_INFO",json.read("{}"),Db.now()+600000,"test-admin",null,null,true);
        var target=db.one("SELECT * FROM command_target WHERE task_id=?",running.get("taskId")); String targetId=Db.str(target,"id");
        commands.receipt("PC-1",receipt(Db.str(target,"msg_id"),"EXECUTING",Db.now()));
        devices.offline("PC-1",true); assertThat(Db.str(db.one("SELECT status FROM command_target WHERE id=?",targetId),"status")).isEqualTo("EXECUTING");
        db.update("UPDATE command_target SET executing_at=? WHERE id=?",Db.now()-60000,targetId); commands.expire(targetId);
        assertThat(Db.str(db.one("SELECT status FROM command_target WHERE id=?",targetId),"status")).isEqualTo("FAILED");
    }
    @Test void failedCloudAckCannotDispatchAndRestartResumesSameAck() {
        activate("PC-1");
        db.update("UPDATE cloud_binding SET school_id='cloud-school',sp_id='sp-1',base_url=?,credentials_cipher=?,expires_at=?,connection_state='ONLINE' WHERE id=1",client.baseUrl(),secrets.encrypt(json.write(Map.of("accessToken","access","refreshToken","refresh"))),Db.now()+3600000);
        String commandId=Db.id(); var c=cloudCommand(commandId,1); inbox.ingest(json.read("{\"commands\":["+c+"],\"nextSeq\":1}"));
        var ackIds=new ArrayList<String>(); var ackBodies=new ArrayList<String>(); var count=new AtomicInteger();
        handler.set((path,body)->{
            if(path.endsWith("/commands/ack")) {
                ackIds.add(headers.get().get("requestId")); ackBodies.add(body);
                return new Reply(count.getAndIncrement()==0?503:200,"{}");
            }
            if(path.endsWith("/commands/pending")) return new Reply(200,"{\"commands\":[],\"nextSeq\":1}");
            return new Reply(200,"{\"accepted\":true}");
        });
        new CloudCoordinator(db,json,secrets,props,client,inbox,tx,school,audit).tick();
        assertThat((List<?>)commands.pending(deviceId("PC-1"),0,100).get("commands")).isEmpty();
        db.update("UPDATE cloud_binding SET next_control_at=0 WHERE id=1"); db.update("UPDATE cloud_inbox SET next_attempt_at=0");
        new CloudCoordinator(db,json,secrets,props,client,inbox,tx,school,audit).tick();
        assertThat(new HashSet<>(ackIds)).hasSize(1); assertThat(ackIds).hasSize(2); assertThat(new HashSet<>(ackBodies)).hasSize(1);
        assertThat((List<?>)commands.pending(deviceId("PC-1"),0,100).get("commands")).hasSize(1);
    }
    @Test void rejectsExpiredWrongSchoolAndUnknownDevicesWithoutCreatingTasks() {
        activate("PC-1"); db.update("UPDATE cloud_binding SET school_id='cloud-school',sp_id='sp-1' WHERE id=1");
        var expired=(tools.jackson.databind.node.ObjectNode)cloudCommand(Db.id(),1); expired.put("expiresAt",Db.now()-1);
        var scope=(tools.jackson.databind.node.ObjectNode)cloudCommand(Db.id(),2); scope.put("schoolId","other-school");
        var missing=(tools.jackson.databind.node.ObjectNode)cloudCommand(Db.id(),3); missing.put("sn","UNKNOWN");
        inbox.ingest(json.read("{\"commands\":["+expired+","+scope+","+missing+"],\"nextSeq\":3}"));
        assertThat(db.count("SELECT COUNT(*) FROM command_task")).isZero();
        assertThat(db.list("SELECT reason FROM cloud_inbox ORDER BY seq").stream().map(r->Db.str(r,"reason")).toList()).containsExactly("E_COMMAND_EXPIRED","E_SCOPE_DENIED","E_DEVICE_NOT_FOUND");
        assertThat(db.count("SELECT after_seq FROM cloud_binding WHERE id=1")).isEqualTo(3);
    }
    @Test void batchIsRetainedUntilCloudExplicitlyConfirmsPersistence() {
        activate("PC-1");
        db.update("UPDATE cloud_binding SET school_id='cloud-school',sp_id='sp-1',base_url=?,credentials_cipher=?,expires_at=?,connection_state='ONLINE' WHERE id=1",client.baseUrl(),secrets.encrypt(json.write(Map.of("accessToken","access","refreshToken","refresh"))),Db.now()+3600000);
        var requests=new ArrayList<String>(); var bodies=new ArrayList<String>(); var count=new AtomicInteger();
        handler.set((path,body)->{
            if(path.endsWith("/device-states:batch")) {
                requests.add(headers.get().get("requestId")); bodies.add(body);
                return new Reply(200,count.getAndIncrement()==0?"{}":"{\"accepted\":true}");
            }
            if(path.endsWith("/commands/pending")) return new Reply(200,"{\"commands\":[],\"nextSeq\":0}");
            return new Reply(200,"{\"accepted\":true}");
        });
        cloud.tick();
        assertThat(db.count("SELECT COUNT(*) FROM cloud_outbox WHERE kind='device-states:batch' AND state='READY'")).isEqualTo(1);
        db.update("UPDATE cloud_binding SET next_control_at=0 WHERE id=1"); db.update("UPDATE cloud_outbox SET next_attempt_at=0");
        cloud.tick();
        assertThat(db.count("SELECT COUNT(*) FROM cloud_outbox WHERE kind='device-states:batch'")).isZero();
        assertThat(requests).hasSize(2); assertThat(new HashSet<>(requests)).hasSize(1); assertThat(new HashSet<>(bodies)).hasSize(1);
    }
    @Test void dispatchSignalRequiresRealTransactionCommit() {
        activate("PC-1");
        var events=new AtomicInteger();
        ApplicationListener<org.springframework.context.ApplicationEvent> listener=e->{
            if(e instanceof org.springframework.context.PayloadApplicationEvent<?> p && p.getPayload() instanceof DispatchSignal.Ready) events.incrementAndGet();
        }; context.addApplicationListener(listener);
        try {
            tx.executeWithoutResult(s->{
                commands.create(List.of(deviceId("PC-1")),"DEVICE_INFO",json.read("{}"),Db.now()+600000,"test-admin",null,null,true);
                assertThat(events.get()).isZero(); s.setRollbackOnly();
            });
            assertThat(events.get()).isZero(); assertThat(db.count("SELECT COUNT(*) FROM command_task")).isZero();
            tx.executeWithoutResult(s->{
                commands.create(List.of(deviceId("PC-1")),"DEVICE_INFO",json.read("{}"),Db.now()+600000,"test-admin",null,null,true);
                assertThat(events.get()).isZero();
            });
            assertThat(events.get()).isEqualTo(1); assertThat(db.count("SELECT COUNT(*) FROM command_target")).isEqualTo(1);
        } finally { context.removeApplicationListener(listener); }
    }
    @Test void asyncDispatcherBoundsConcurrencyPreservesOrderAndTerminalResults() {
        activate("PC-1"); activate("PC-2");
        db.update("UPDATE device SET online=TRUE,last_seen_at=?",Db.now());
        for(int i=0;i<3;i++) commands.create(List.of(deviceId("PC-1")),"DEVICE_INFO",json.read("{}"),Db.now()+600000,"test-admin",null,null,true);
        commands.create(List.of(deviceId("PC-2")),"DEVICE_INFO",json.read("{}"),Db.now()+600000,"test-admin",null,null,true);
        record Sent(String sn,String wire,CompletableFuture<Void> ack) {}
        var sent=new CopyOnWriteArrayList<Sent>(); var transport=mock(MqttGateway.class);
        when(transport.connected()).thenReturn(true);
        when(transport.publishAsync(anyString(),anyString())).thenAnswer(call->{
            var f=new CompletableFuture<Void>(); sent.add(new Sent(call.getArgument(0),call.getArgument(1),f)); return f;
        });
        var dispatcher=new CommandDispatcher(db,transport,true,2);
        try {
            dispatcher.wake(); await().atMost(Duration.ofSeconds(5)).until(()->sent.size()==2);
            assertThat(sent.stream().map(Sent::sn)).containsExactlyInAnyOrder("PC-1","PC-2");
            assertThat(dispatcher.inFlight()).isEqualTo(2);
            var second=sent.stream().filter(s->s.sn().equals("PC-2")).findFirst().orElseThrow();
            String msg=json.read(second.wire()).path("msgId").asText();
            commands.receipt("PC-2",receipt(msg,"SUCCESS",Db.now())); second.ack().complete(null);
            var first=sent.stream().filter(s->s.sn().equals("PC-1")).findFirst().orElseThrow(); first.ack().complete(null);
            await().atMost(Duration.ofSeconds(5)).until(()->sent.size()==3); sent.get(2).ack().complete(null);
            await().atMost(Duration.ofSeconds(5)).until(()->sent.size()==4); sent.get(3).ack().complete(null);
            await().atMost(Duration.ofSeconds(5)).until(()->dispatcher.inFlight()==0);
            assertThat(Db.str(db.one("SELECT status FROM command_target WHERE msg_id=?",msg),"status")).isEqualTo("SUCCESS");
            assertThat(sent.stream().filter(s->s.sn().equals("PC-1")).map(s->json.read(s.wire()).path("msgId").asText()).toList())
                .containsExactlyElementsOf(db.list("SELECT msg_id FROM command_target WHERE device_id=? ORDER BY seq",deviceId("PC-1")).stream().map(r->Db.str(r,"msg_id")).toList());
        } finally { sent.forEach(s->s.ack().complete(null)); dispatcher.close(); }
        // 模拟重建调度器，恢复同一条未认领记录；已认领记录不能重投。
        db.update("UPDATE command_target SET status='EXECUTING' WHERE status='DELIVERED'");
        var task=commands.create(List.of(deviceId("PC-1")),"DEVICE_INFO",json.read("{}"),Db.now()+600000,"test-admin",null,null,true);
        var restarted=new CommandDispatcher(db,transport,true,2);
        try {
            restarted.wake(); await().atMost(Duration.ofSeconds(5)).until(()->sent.size()==5);
            assertThat(json.read(sent.get(4).wire()).path("msgId").asText()).isEqualTo(Db.str(db.one("SELECT msg_id FROM command_target WHERE task_id=?",task.get("taskId")),"msg_id"));
            sent.get(4).ack().complete(null); await().atMost(Duration.ofSeconds(5)).until(()->restarted.inFlight()==0);
        } finally { sent.forEach(s->s.ack().complete(null)); restarted.close(); }
    }
    private void bindCloud() {
        db.update("UPDATE cloud_binding SET school_id='cloud-school',sp_id='sp-1',base_url=?,credentials_cipher=?,expires_at=?,connection_state='ONLINE',poll_after_ms=30000 WHERE id=1",client.baseUrl(),secrets.encrypt(json.write(Map.of("accessToken","access","refreshToken","refresh"))),Db.now()+3600000);
    }
    @Test void staleQuerySnapshotCannotRepublishAReservedTarget() throws Exception {
        activate("PC-1"); db.update("UPDATE device SET online=TRUE,last_seen_at=?",Db.now());
        commands.create(List.of(deviceId("PC-1")),"DEVICE_INFO",json.read("{}"),Db.now()+600000,"test-admin",null,null,true);
        var selected=new CountDownLatch(1); var release=new CountDownLatch(1); var reserved=new CountDownLatch(1);
        var snapshot=new Db(db.jdbc) {
            @Override public List<Map<String,Object>> list(String sql,Object... args) {
                var rows=super.list(sql,args); selected.countDown();
                try { release.await(5,TimeUnit.SECONDS); } catch(InterruptedException e) { Thread.currentThread().interrupt(); }
                return rows;
            }
            @Override public int update(String sql,Object... args) { try { return super.update(sql,args); } finally { reserved.countDown(); } }
        };
        var transport=mock(MqttGateway.class); when(transport.connected()).thenReturn(true);
        var dispatcher=new CommandDispatcher(snapshot,transport,true,2);
        try {
            dispatcher.wake(); assertThat(selected.await(3,TimeUnit.SECONDS)).isTrue();
            // 复现查询完成后、实际发送前已记录 PUBACK 的时间窗口。
            db.update("UPDATE command_delivery SET next_attempt_at=?",Db.now()+30000);
            db.update("UPDATE command_target SET status='DELIVERED',delivered_at=?",Db.now());
            release.countDown(); assertThat(reserved.await(3,TimeUnit.SECONDS)).isTrue();
            verify(transport,never()).publishAsync(anyString(),anyString());
        } finally { release.countDown(); dispatcher.close(); }
    }
    @Test void slowUploadCannotBlockPollingAcknowledgmentOrHeartbeat() throws Exception {
        activate("PC-1"); bindCloud(); String commandId=Db.id();
        inbox.ingest(json.read("{\"commands\":["+cloudCommand(commandId,1)+"],\"nextSeq\":1}"));
        var entered=new CountDownLatch(1); var release=new CountDownLatch(1); var polls=new AtomicInteger(); var heartbeats=new AtomicInteger();
        handler.set((path,body)->{
            if(path.endsWith(":batch")) { entered.countDown(); try { release.await(5,TimeUnit.SECONDS); } catch(InterruptedException e) { Thread.currentThread().interrupt(); } }
            if(path.endsWith("/commands/pending")) { polls.incrementAndGet(); return new Reply(200,"{\"commands\":[],\"nextSeq\":1,\"pendingCount\":0}"); }
            if(path.endsWith("/heartbeat")) heartbeats.incrementAndGet();
            return new Reply(200,"{\"accepted\":true}");
        });
        var worker=new CloudCoordinator(db,json,secrets,props,client,inbox,tx,school,audit);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var upload=pool.submit(worker::uploadTick);
            try {
                assertThat(entered.await(3,TimeUnit.SECONDS)).isTrue();
                worker.pollTick(); worker.acknowledgeTick(); worker.controlTick();
                assertThat(upload.isDone()).isFalse(); assertThat(polls.get()).isEqualTo(1); assertThat(heartbeats.get()).isEqualTo(1);
                assertThat(Db.str(db.one("SELECT state FROM cloud_inbox WHERE command_id=?",commandId),"state")).isEqualTo("ACCEPTED");
            } finally { release.countDown(); upload.get(5,TimeUnit.SECONDS); worker.close(); }
        }
    }
    @Test void concurrentUnauthorizedLanesShareOneTokenRotation() throws Exception {
        activate("PC-1"); bindCloud();
        var initialRequests=new CountDownLatch(2); var rotations=new AtomicInteger();
        handler.set((path,body)->{
            if(path.endsWith("/token/rotate")) {
                rotations.incrementAndGet(); return new Reply(200,json.write(Map.of("accessToken","new-access","refreshToken","new-refresh","expiresAt",Db.now()+3600000)));
            }
            if(headers.get().get("authorization").equals("Bearer access")) {
                initialRequests.countDown(); try { initialRequests.await(3,TimeUnit.SECONDS); } catch(InterruptedException e) { Thread.currentThread().interrupt(); }
                return new Reply(401,"{\"code\":\"E_TOKEN_EXPIRED\"}");
            }
            return new Reply(200,path.endsWith("/commands/pending")?"{\"commands\":[],\"nextSeq\":0}":"{\"accepted\":true}");
        });
        var worker=new CloudCoordinator(db,json,secrets,props,client,inbox,tx,school,audit);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var poll=pool.submit(worker::pollTick); var upload=pool.submit(worker::uploadTick);
            poll.get(8,TimeUnit.SECONDS); upload.get(8,TimeUnit.SECONDS);
            assertThat(initialRequests.getCount()).isZero(); assertThat(rotations.get()).isEqualTo(1);
            assertThat(db.count("SELECT COUNT(*) FROM cloud_outbox WHERE state='READY'")).isZero();
        } finally { worker.close(); }
    }
    @Test void notificationStormCannotBypassFailureBackoff() throws Exception {
        bindCloud(); var calls=new AtomicInteger();
        handler.set((path,body)->{ calls.incrementAndGet(); return new Reply(503,"{\"code\":\"E_SERVER_UNAVAILABLE\"}"); });
        var worker=new CloudCoordinator(db,json,secrets,props,client,inbox,tx,school,audit);
        try {
            worker.pollTick(); for(int i=0;i<100;i++) worker.requestPoll();
            Thread.sleep(100); assertThat(calls.get()).isEqualTo(1);
        } finally { worker.close(); }
    }
}
