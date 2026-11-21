package io.github.classaegis.server;

import io.github.classaegis.server.campus.*;
import io.github.classaegis.server.common.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.web.server.LocalServerPort;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 复用真实 MySQL 环境与现有协议回归；新增流程单独验证。 */
class CampusOperationsIT extends CampusIntegrationIT {
    @Autowired NotificationService notices; @Autowired ConfigurationService configurations; @Autowired DiagnosticService diagnostics;
    @LocalServerPort int port;
    @TempDir Path artifacts;
    String target(String sn) {
        activate(sn); String id=deviceId(sn);
        devices.heartbeat(sn,json.read(json.write(Map.of("sn",sn,"capabilities",List.of("SEND_MESSAGE","DIAGNOSTICS_COLLECT"),"metrics",Map.of())))); return id;
    }
    tools.jackson.databind.JsonNode notice(String id,String requestId) {
        return json.read(json.write(Map.of("requestId",requestId,"deviceIds",List.of(id),"title","课堂通知","body","请在课间完成检查","priority","NORMAL","mode","normal","ttlSeconds",30,"expiresAt",Db.now()+600000)));
    }
    String preview(List<String> ids,String patch) { return json.read(json.write(configurations.preview(json.read(json.write(Map.of("deviceIds",ids,"patch",json.read(patch)))),"admin"))).path("previewId").asText(); }
    @Test void consoleQueriesExposeDeviceNamesAndPersistedDiagnosticProgress() throws Exception {
        String first=target("CONSOLE-A"),second=target("CONSOLE-B");
        var request=json.read(json.write(diagnostics.request(first,"admin")));
        diagnostics.request(second,"admin");
        String reportId=Db.id();
        diagnostics.submit(first,json.read(json.write(Map.of("reportId",reportId,"requestId",request.path("requestId").asText(),"summary","console report","report","diagnostic text"))));
        var auditor=jwt().authorities(new SimpleGrantedAuthority("ROLE_AUDITOR"));
        mvc.perform(get("/api/v1/diagnostics/requests")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/diagnostics/requests").with(auditor).param("deviceId",first))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].sn").value("CONSOLE-A"))
            .andExpect(jsonPath("$[0].report_id").value(reportId)).andExpect(jsonPath("$[0].command_status").value("PENDING"));
        mvc.perform(get("/api/v1/diagnostics/requests").with(auditor).param("deviceId",Db.id()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/diagnostics/requests").with(auditor).param("limit","101")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/diagnostics/reports").with(auditor).param("deviceId",first))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].sn").value("CONSOLE-A"));
        mvc.perform(get("/api/v1/device-configurations").with(auditor))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].sn").value("CONSOLE-A"));
    }
    @Test void notificationCreateAndEventsAreIdempotentAndReadDoesNotRegress() {
        String id=target("NOTICE-1"); var body=notice(id,Db.id()); notices.create(body,"admin"); notices.create(body,"admin");
        assertThat(db.count("SELECT COUNT(*) FROM campus_notification")).isEqualTo(1); assertThat(db.count("SELECT COUNT(*) FROM command_task")).isEqualTo(1);
        String msg=Db.str(db.one("SELECT msg_id FROM command_target"),"msg_id"); long now=Db.now();
        var read=Map.of("eventId",Db.id(),"msgId",msg,"state","ACKNOWLEDGED","ts",now);
        var late=Map.of("eventId",Db.id(),"msgId",msg,"state","DISPLAYED","ts",now+1);
        var events=json.read(json.write(Map.of("events",List.of(read,late)))); notices.events(id,events); notices.events(id,events);
        assertThat(db.count("SELECT COUNT(*) FROM notification_event")).isEqualTo(2);
        assertThat(Db.str(db.one("SELECT state FROM notification_delivery"),"state")).isEqualTo("ACKNOWLEDGED");
        String second=target("NOTICE-2"); assertThatThrownBy(()->notices.events(second,events)).isInstanceOf(ApiException.class);
        assertThat(db.count("SELECT COUNT(*) FROM cloud_outbox WHERE body LIKE '%请在课间%'")).isZero();
    }
    @Test void invalidEventRollsBackWholeBatch() {
        String id=target("ATOMIC-1"); notices.create(notice(id,Db.id()),"admin"); String msg=Db.str(db.one("SELECT msg_id FROM command_target"),"msg_id");
        var valid=Map.of("eventId",Db.id(),"msgId",msg,"state","DISPLAYED","ts",Db.now());
        var invalid=Map.of("eventId",Db.id(),"msgId",Db.id(),"state","DISPLAYED","ts",Db.now());
        assertThatThrownBy(()->notices.events(id,json.read(json.write(Map.of("events",List.of(valid,invalid)))))).isInstanceOf(ApiException.class);
        assertThat(db.count("SELECT COUNT(*) FROM notification_event")).isZero();
    }
    @Test void batchPreviewConflictsRollbackAndApplyCanBeRetried() {
        String a=target("CONFIG-A"),b=target("CONFIG-B"); String old=preview(List.of(a,b),"{\"audio\":{\"volume\":80}}");
        String single=preview(List.of(b),"{\"audio\":{\"volume\":20}}"); configurations.apply(single,"admin");
        assertThatThrownBy(()->configurations.apply(old,"admin")).isInstanceOf(ApiException.class);
        assertThat(db.count("SELECT COUNT(*) FROM device_configuration WHERE device_id=?",a)).isZero();
        String fresh=preview(List.of(a,b),"{\"audio\":{\"volume\":80}}"); var first=configurations.apply(fresh,"admin"); assertThat(configurations.apply(fresh,"admin")).isEqualTo(json.read(json.write(first)));
        assertThat(Db.num(db.one("SELECT revision FROM device_configuration WHERE device_id=?",b),"revision")).isEqualTo(2);
    }
    @Test void oldConfigurationReportsCannotRollbackAppliedRevision() {
        String id=target("SYNC-1"); configurations.apply(preview(List.of(id),"{\"audio\":{\"volume\":45}}"),"admin"); long now=Db.now();
        configurations.sync(id,json.read(json.write(Map.of("appliedRevision",1,"observed",Map.of("audio",Map.of("volume",45)),"ts",now))));
        configurations.sync(id,json.read(json.write(Map.of("appliedRevision",0,"observed",Map.of(),"ts",now+1))));
        assertThat(Db.num(db.one("SELECT applied_revision FROM device_configuration WHERE device_id=?",id),"applied_revision")).isEqualTo(1);
        configurations.sync(id,json.read(json.write(Map.of("appliedRevision",1,"observed",Map.of("audio",Map.of("volume",10)),"ts",now+2))));
        assertThat(json.read(json.write(configurations.detail(id))).path("state").asText()).isEqualTo("DRIFTED");
    }
    @Test void concurrentPreviewsOnlyOneCanApply() throws Exception {
        String id=target("RACE-CONFIG"); String a=preview(List.of(id),"{\"audio\":{\"volume\":10}}"),b=preview(List.of(id),"{\"audio\":{\"volume\":20}}");
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var start=new CountDownLatch(1); var tasks=new ArrayList<Future<Boolean>>();
            for(String p:List.of(a,b)) tasks.add(pool.submit(()->{ start.await(); try { configurations.apply(p,"admin"); return true; } catch(ApiException e) { return false; } }));
            start.countDown(); int wins=0; for(var task:tasks) if(task.get(10,TimeUnit.SECONDS)) wins++; assertThat(wins).isEqualTo(1);
        }
    }
    @Test void diagnosticsAreBoundedRedactedAndCannotCrossDevices() {
        String id=target("DIAG-1"); var request=json.read(json.write(diagnostics.request(id,"admin")));
        var body=json.read(json.write(Map.of("reportId",Db.id(),"requestId",request.path("requestId").asText(),"summary","Connection check","report","Authorization: Bearer private-token\npassword=private-password")));
        diagnostics.submit(id,body); diagnostics.submit(id,body);
        assertThat(db.count("SELECT COUNT(*) FROM diagnostic_report")).isEqualTo(1);
        assertThat(Db.str(db.one("SELECT report FROM diagnostic_report"),"report")).doesNotContain("private-token","private-password");
        assertThatThrownBy(()->diagnostics.request(id,"admin")).isInstanceOf(ApiException.class);
        String other=target("DIAG-2"); assertThatThrownBy(()->diagnostics.submit(other,body)).isInstanceOf(ApiException.class);
        assertThat(db.count("SELECT COUNT(*) FROM cloud_outbox WHERE body LIKE '%private-token%'")).isZero();
    }
    @Test void diagnosticStorageBudgetPrunesOldestAndOversizeIsRejected() {
        String a=target("BUDGET-A"),b=target("BUDGET-B"),c=target("BUDGET-C");
        var limited=new DiagnosticService(db,json,school,commands,audit,DiagnosticService.REPORT_BYTES,14);
        for(String id:List.of(a,b)) {
            var request=json.read(json.write(diagnostics.request(id,"admin")));
            tx.executeWithoutResult(ignored->limited.submit(id,json.read(json.write(Map.of("reportId",Db.id(),"requestId",request.path("requestId").asText(),"summary","budget","report","x".repeat(160000))))));
        }
        assertThat(db.count("SELECT COUNT(*) FROM diagnostic_report")).isEqualTo(1);
        assertThat(db.count("SELECT SUM(size_bytes) FROM diagnostic_report")).isLessThanOrEqualTo(DiagnosticService.REPORT_BYTES);
        var request=json.read(json.write(diagnostics.request(c,"admin")));
        assertThatThrownBy(()->diagnostics.submit(c,json.read(json.write(Map.of("reportId",Db.id(),"requestId",request.path("requestId").asText(),"summary","oversized","report","中".repeat(100000)))))).isInstanceOf(ApiException.class);
    }
    @Test void deviceChannelRejectsAdminTokensAndAuditorCannotMutate() throws Exception {
        String id=target("AUTH-1");
        mvc.perform(post("/api/v1/notifications").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_AUDITOR"))).contentType("application/json").content(json.write(notice(id,Db.id())))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/device-channel/AUTH-1/configuration/sync").header("Authorization","Bearer admin-jwt").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/device-configurations/preview").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_AUDITOR"))).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/diagnostics/devices/"+id+"/requests").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_AUDITOR")))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/device-channel/AUTH-1/notification-events").contentType("application/json").content("x".repeat(1024*1024+1))).andExpect(status().is(413));
    }
    @Test void quietHoursRequireExplicitConfirmationAndTemplatesHaveVersions() {
        String id=target("QUIET-1");
        configurations.apply(preview(List.of(id),"{\"notifications\":{\"timeZone\":\"UTC\",\"quietHours\":[{\"start\":\"00:00\",\"end\":\"12:00\"},{\"start\":\"12:00\",\"end\":\"00:00\"}]}}"),"admin");
        var body=notice(id,Db.id());
        assertThatThrownBy(()->notices.create(body,"admin")).isInstanceOf(ApiException.class).hasMessageContaining("quiet hours");
        var confirmed=(tools.jackson.databind.node.ObjectNode)body.deepCopy();confirmed.put("confirmQuietHours",true);
        notices.create(confirmed,"admin");assertThat(db.count("SELECT COUNT(*) FROM campus_notification")).isEqualTo(1);
        var template=json.read("{\"name\":\"放学提醒\",\"revision\":0,\"content\":{\"title\":\"提醒\",\"body\":\"检查电源\",\"priority\":\"NORMAL\",\"mode\":\"normal\",\"ttlSeconds\":15}}");
        notices.template("dismissal",template,"admin");
        assertThatThrownBy(()->notices.template("dismissal",template,"admin")).isInstanceOf(ApiException.class);
    }
    @Test @EnabledIfEnvironmentVariable(named="SP_GO_CONTRACT",matches="true")
    void realGoCoreAndAbilityUseJavaSignaturesAndCampusHttpEndpoints() throws Exception {
        var credentials=activate("GO-CAMPUS"); String id=deviceId("GO-CAMPUS");
        devices.heartbeat("GO-CAMPUS",json.read(json.write(Map.of("sn","GO-CAMPUS","capabilities",List.of("SEND_MESSAGE","DIAGNOSTICS_COLLECT","CONFIGURATION_APPLY"),"metrics",Map.of()))));
        configurations.apply(preview(List.of(id),"{\"audio\":{\"volume\":65,\"muted\":false}}"),"admin");
        notices.create(notice(id,Db.id()),"admin"); diagnostics.request(id,"admin");
        Path service=Path.of("../../classaegis-service").toAbsolutePath().normalize();
        var process=new ProcessBuilder("go","test","./internal/core","-run","^TestLiveCampusSP$","-count=1","-v").directory(service.toFile());
        var env=process.environment();
        env.put("SP_CAMPUS_TEST_URL","http://127.0.0.1:"+port+"/api/v1");env.put("SP_CAMPUS_SN","GO-CAMPUS");
        env.put("SP_CAMPUS_DEVICE_SECRET",credentials.get("deviceSecret").toString());env.put("SP_CAMPUS_MQTT_TOKEN",credentials.get("mqttToken").toString());
        env.put("SP_CAMPUS_RECEIPTS",artifacts.resolve("receipts.json").toString());
        env.put("GOCACHE",service.resolve("../.tools/go-cache").normalize().toString());env.put("GOMODCACHE",service.resolve(".gomodcache").toString());
        Path log=artifacts.resolve("go-contract.log");
        Process child=process.redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertThat(child.waitFor(90,TimeUnit.SECONDS)).as("Go contract completed").isTrue();
            assertThat(child.exitValue()).withFailMessage(Files.readString(log)).isZero();
            Files.copy(log,Path.of("target/campus-go-contract.log"),StandardCopyOption.REPLACE_EXISTING);
        } finally { if(child.isAlive()) child.destroyForcibly(); }
        for(var raw:json.read(Files.readString(artifacts.resolve("receipts.json")))) commands.receipt("GO-CAMPUS",json.read(raw.asText()));
        assertThat(db.count("SELECT COUNT(*) FROM command_target WHERE status='SUCCESS'")).isEqualTo(2);
        assertThat(Db.str(db.one("SELECT state FROM notification_delivery"),"state")).isEqualTo("ACKNOWLEDGED");
        assertThat(db.count("SELECT COUNT(*) FROM diagnostic_report")).isEqualTo(1);
        var state=json.read(json.write(configurations.detail(id)));
        assertThat(state.path("state").asText()).isEqualTo("APPLIED");assertThat(state.path("observed").path("audio").path("volume").intValue()).isEqualTo(65);
    }
}
