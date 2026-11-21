package io.github.classaegis.server;

import io.github.classaegis.server.extensions.*;
import io.github.classaegis.server.common.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import tools.jackson.databind.JsonNode;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class FeatureExtensionsIT extends CampusIntegrationIT {
    @Autowired FeaturePolicyService policies;@Autowired FeatureReportService reports;@Autowired FeatureAccessService access;@Autowired FeatureExitService exits;
    @Autowired FeatureAssetService assets;
    JsonNode n(Object value) { return json.read(json.write(value)); }
    String enroll(String sn,String...caps) { activate(sn);String id=deviceId(sn);db.update("UPDATE device SET capabilities=? WHERE id=?",json.write(List.of(caps)),id);return id; }
    JsonNode policy(String feature,String device,Object config) { return n(Map.of("name","校内策略","feature",feature,"enabled",true,"deviceIds",List.of(device),"config",config)); }
    JsonNode event(String kind,Object data,long at) { return n(Map.of("reportId",Db.id(),"kind",kind,"occurredAt",at,"data",data)); }
    Object inventory(String version) { return Map.of("platform","Windows","osVersion",version,"licenseStatus","UNLICENSED","apps",List.of(Map.of("appId","test.app","name","示例软件","version","1","publisher","测试","running",true,"compliant",false))); }
    JsonNode teacher(boolean sync,List<Object> appointments) { return n(Map.of("name","林老师","subject","语文","userId","test-admin","syncEnabled",sync,"appointments",appointments)); }
    String room() {String a=Db.id(),b=Db.id(),c=Db.id();db.update("INSERT INTO campus_place(id,school_id,kind,name) VALUES(?,?,'BUILDING','教学楼')",a,school.id());db.update("INSERT INTO campus_place(id,school_id,parent_id,kind,name) VALUES(?,?,?,'FLOOR','一楼')",b,school.id(),a);db.update("INSERT INTO campus_place(id,school_id,parent_id,kind,name) VALUES(?,?,?,'ROOM','一班')",c,school.id(),b);return c;}
    @Test void policyIsDurableAndConcurrentApplyReusesExactlyOneSignedTask() throws Exception {
        String d=enroll("EXT-A","extensions.policy.desktop.v1");
        var saved=n(policies.save(null,policy("desktop",d,Map.of("assistantVisible",true,"breakLock",true,"disablePasswordUnlock",true,"lockWallpaperId","")),"test-admin"));
        var body=n(Map.of("requestId",Db.id(),"revision",1));String id=saved.path("id").asText();
        try(var threads=Executors.newVirtualThreadPerTaskExecutor()) {var a=threads.submit(()->policies.apply(id,body,"test-admin"));var b=threads.submit(()->policies.apply(id,body,"test-admin"));assertThat(n(a.get()).path("taskId")).isEqualTo(n(b.get()).path("taskId"));}
        assertThat(db.count("SELECT COUNT(*) FROM command_task")).isEqualTo(1);
        assertThat(Db.str(db.one("SELECT wire FROM command_target WHERE device_id=?",d),"wire")).contains("FEATURE_POLICY_APPLY","sig");
        assertThat(n(commands.pending(d,0,10)).path("commands").size()).isEqualTo(1);
        assertThatThrownBy(()->policies.apply(id,n(Map.of("requestId",body.path("requestId").asText(),"revision",2)),"test-admin")).isInstanceOf(ApiException.class);
    }
    @Test void policyConflictsBlockPublicationAndRestoreAppendsARevision() {
        String device=enroll("POLICY-HISTORY","extensions.policy.desktop.v1");
        var original=Map.of("assistantVisible",true,"breakLock",true,"disablePasswordUnlock",true,"lockWallpaperId","");
        var changed=Map.of("assistantVisible",false,"breakLock",true,"disablePasswordUnlock",true,"lockWallpaperId","");
        String id=n(policies.save(null,policy("desktop",device,original),"test-admin")).path("id").asText();
        String other=n(policies.save(null,policy("desktop",device,changed),"test-admin")).path("id").asText();
        assertThat(n(policies.conflicts(id)).get(0).path("id").asText()).isEqualTo(other);
        assertThatThrownBy(()->policies.apply(id,n(Map.of("revision",1,"requestId",Db.id())),"test-admin"))
            .isInstanceOfSatisfying(ApiException.class,error->assertThat(error.code).isEqualTo("E_POLICY_CONFLICT"));
        var update=(tools.jackson.databind.node.ObjectNode)policy("desktop",device,changed);
        update.put("revision",1);
        policies.save(id,update,"test-admin");
        var restored=n(policies.restore(id,n(Map.of("revision",2,"sourceRevision",1,"note","Return to previous configuration")),"test-admin"));
        assertThat(restored.path("revision").asInt()).isEqualTo(3);
        assertThat(n(policies.history(id,0,20)).path("items").get(0).path("restored_from").asInt()).isEqualTo(1);
        assertThat(db.count("SELECT COUNT(*) FROM command_task")).isZero();
    }
    @Test void legacyClientsAreNotSentUnsupportedCommandsAndGenericApiCannotBypassGate() {
        String d=enroll("EXT-OLD");var b=n(Map.of("requestId",Db.id(),"action","SOFTWARE_INVENTORY","parameters",Map.of(),"deviceIds",List.of(d)));
        assertThatThrownBy(()->policies.action(b,"test-admin")).isInstanceOf(ApiException.class).hasMessageContaining("未声明支持");
        assertThat(db.count("SELECT COUNT(*) FROM command_task")).isZero();
        assertThatThrownBy(()->commands.create(List.of(d),"SOFTWARE_INVENTORY",n(Map.of()),Db.now()+60000,"test-admin",null,null,true)).isInstanceOf(ApiException.class);
    }
    @Test void reportsAreIdempotentAndOldInventoryCannotReplaceNewerSnapshot() {
        String d=enroll("INV-A"),other=enroll("INV-B");long now=Db.now();var current=event("INVENTORY",inventory("Windows 11"),now);
        assertThat(n(reports.submit(d,current))).isEqualTo(n(reports.submit(d,current)));
        reports.submit(d,event("INVENTORY",inventory("Windows 10"),now-1000));
        assertThat(Db.str(db.one("SELECT os_version FROM feature_inventory WHERE device_id=?",d),"os_version")).isEqualTo("Windows 11");
        assertThatThrownBy(()->reports.submit(other,current)).isInstanceOf(ApiException.class);
        assertThat(db.count("SELECT COUNT(*) FROM feature_report")).isEqualTo(2);
    }
    @Test void realUsageDeltasAggregateByTeacherAndSubjectWithoutDuplicateCounting() {
        String d=enroll("USE-A"),teacher=n(access.teacher(null,teacher(false,List.of()),"test-admin")).path("id").asText();long now=Db.now();
        var b=event("USAGE",Map.of("teacherId",teacher,"subject","语文","durationSeconds",300,"useCount",2,"blockedCount",3),now);reports.submit(d,b);reports.submit(d,b);
        var result=n(reports.analytics("teacher",now-1000,now+1000,0,20));assertThat(result.path("items").get(0).path("duration_seconds").longValue()).isEqualTo(300);assertThat(result.path("items").get(0).path("label").asText()).isEqualTo("林老师");
        assertThat(n(reports.analytics("subject",now-1000,now+1000,0,20)).path("items").get(0).path("blocked_count").longValue()).isEqualTo(3);
    }
    @Test void activationKeysAreEncryptedScopedAndNeverAppearInJobsOrCommandPayloads() {
        String d=enroll("KEY-A","extensions.os.activate.v1"),other=enroll("KEY-B");String key="ABCDE-FGHIJ-KLMNO-PQRST-UVWXY";
        var b=n(Map.of("requestId",Db.id(),"action","OS_ACTIVATE","parameters",Map.of("activationKey",key),"deviceIds",List.of(d)));
        var task=n(policies.action(b,"test-admin"));assertThat(n(policies.action(b,"test-admin"))).isEqualTo(task);
        var row=db.one("SELECT * FROM feature_request WHERE action='OS_ACTIVATE'");String ref=Db.str(row,"id");
        assertThat(Db.str(row,"secret_cipher")).doesNotContain(key);assertThat(json.write(policies.jobs(0,20))).doesNotContain(key);
        assertThat(Db.str(db.one("SELECT payload FROM command_task WHERE id=?",task.path("taskId").asText()),"payload")).doesNotContain(key);
        assertThat(n(policies.activation(d,ref)).path("activationKey").asText()).isEqualTo(key);
        assertThatThrownBy(()->policies.activation(other,ref)).isInstanceOf(ApiException.class);
        db.update("UPDATE feature_request SET expires_at=0 WHERE id=?",ref);assertThatThrownBy(()->policies.activation(d,ref)).isInstanceOf(ApiException.class);
    }
    @Test void riskIngestionCreatesScopedInboxAndReviewCannotBeOverwritten() {
        String d=enroll("RISK-A");var recipients=Map.of("LOW",List.of(),"MEDIUM",List.of(),"HIGH",List.of("test-admin"));var responses=Map.of("LOW",List.of("NOTIFY"),"MEDIUM",List.of("TTS"),"HIGH",List.of("LOCK"));
        policies.save(null,policy("risk",d,Map.of("avoidLessons",true,"sampleSeconds",30,"verifySamples",3,"retentionDays",30,"categories",List.of("game"),"threshold",80,"recipients",recipients,"responses",responses)),"test-admin");
        var b=event("RISK",Map.of("category","game","level","HIGH","confidence",0.95,"summary","示例识别结果"),Db.now());reports.submit(d,b);reports.submit(d,b);
        assertThat(n(access.alerts("test-admin",0,20)).path("total").longValue()).isEqualTo(1);
        String id=b.path("reportId").asText();var review=n(Map.of("decision","CONFIRMED","note","人工核对"));reports.review(id,review,"test-admin");reports.review(id,review,"test-admin");
        assertThatThrownBy(()->reports.review(id,n(Map.of("decision","IGNORED","note","覆盖")),"test-admin")).isInstanceOf(ApiException.class);
        assertThat(db.count("SELECT COUNT(*) FROM command_task")).isZero(); // 收到告警不擅自触发锁屏。
    }
    @Test void synchronizedGrantsAreReadOnlyAndDisableOnlyRemovesSynchronizedSource() {
        String room=room();var t=n(access.teacher(null,teacher(true,List.of(Map.of("role","SUBJECT_TEACHER","roomIds",List.of(room)))),"test-admin"));String teacher=t.path("id").asText();
        var synced=db.one("SELECT * FROM feature_grant WHERE source='SYNC'");assertThatThrownBy(()->access.revoke(Db.str(synced,"id"),1,"test-admin")).isInstanceOf(ApiException.class);
        access.grant(null,n(Map.of("teacherId",teacher,"roomIds",List.of(room),"actions",List.of("view","release"),"expiresAt",Db.now()+60000)),"test-admin");
        var update=(tools.jackson.databind.node.ObjectNode)teacher(false,List.of());update.put("revision",1);access.teacher(teacher,update,"test-admin");
        assertThat(db.count("SELECT COUNT(*) FROM feature_grant WHERE source='SYNC'")).isZero();assertThat(db.count("SELECT COUNT(*) FROM feature_grant WHERE source='MANUAL'")).isEqualTo(1);
        String revision=n(access.directory()).path("clearRevision").asText();var clear=n(Map.of("source","ALL_MANUAL","requestId",Db.id(),"clearRevision",revision));
        assertThat(n(access.clear(clear,"test-admin")).path("deleted").intValue()).isEqualTo(1);assertThat(n(access.clear(clear,"test-admin")).path("deleted").intValue()).isEqualTo(1);
    }
    @Test void exitApprovalIsSingleUseAndRetriedConsumeReturnsOriginalReleaseWindow() {
        String d=enroll("EXIT-A");String policy=n(policies.save(null,policy("exit",d,Map.of("requireIdentity",true,"maxSessionMinutes",10)),"test-admin")).path("id").asText();
        String id=Db.id();var request=n(Map.of("requestId",id,"policyId",policy,"resourceId","program-1","reason","课堂临时使用"));exits.request(d,request);
        assertThatThrownBy(()->exits.consume(d,id,n(Map.of("requestId",Db.id())))).isInstanceOf(ApiException.class);
        exits.decide(id,n(Map.of("decision","APPROVED")),"test-admin");var consume=n(Map.of("requestId",Db.id()));assertThat(n(exits.consume(d,id,consume))).isEqualTo(n(exits.consume(d,id,consume)));
        assertThatThrownBy(()->exits.consume(d,id,n(Map.of("requestId",Db.id())))).isInstanceOf(ApiException.class);
    }
    @Test void deviceTokenDomainsAndRoleBoundariesAreEnforcedByHttp() throws Exception {
        var cred=activate("HTTP-EXT");String token=cred.get("mqttToken").toString();
        var body=event("USB",Map.of("hardwareModel","test","connected",true,"port","USB1"),Db.now());
        mvc.perform(post("/api/v1/device-channel/HTTP-EXT/extensions/reports").header("Authorization","Bearer "+token).contentType("application/json").content(json.write(body))).andExpect(status().isOk());
        mvc.perform(post("/api/v1/device-channel/OTHER/extensions/reports").header("Authorization","Bearer "+token).contentType("application/json").content(json.write(body))).andExpect(status().isUnauthorized());
        var reader=jwt().jwt(j->j.subject("test-admin")).authorities(new SimpleGrantedAuthority("ROLE_AUDITOR"));
        mvc.perform(get("/api/v1/ops/extensions/catalog").with(reader)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/ops/extensions/teachers").with(reader)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/ops/extensions/policies").with(reader).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/ops/extensions/catalog").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
    }
    @Test void networkReportsAreBoundToOwnedTasksAndLateReceiptDoesNotRollBackFinalState() {
        String d=enroll("NET-A","extensions.network.probe.v1"),other=enroll("NET-B");
        String policy=n(policies.save(null,policy("network",d,Map.of("host","192.0.2.1","port",5201,"protocol","TCP","durationSeconds",5,"maxMbps",10)),"test-admin")).path("id").asText();
        var task=n(policies.action(n(Map.of("requestId",Db.id(),"action","NETWORK_PROBE","deviceIds",List.of(d),"parameters",Map.of("policyId",policy))),"test-admin")).path("taskId").asText();
        var report=event("NETWORK",Map.of("taskId",task,"bandwidthMbps",9.1,"jitterMs",3.0,"lossPercent",0.5),Db.now());
        assertThatThrownBy(()->reports.submit(other,report)).isInstanceOf(ApiException.class);reports.submit(d,report);
        var receipt=n(Map.of("reportId",Db.id(),"occurredAt",Db.now(),"taskId",task,"status","EXECUTING"));
        long before=db.count("SELECT COUNT(*) FROM command_receipt");reports.receipt(d,receipt);reports.receipt(d,receipt);
        assertThat(db.count("SELECT COUNT(*) FROM command_receipt")).isEqualTo(before+1);
        assertThatThrownBy(()->reports.receipt(other,receipt)).isInstanceOf(ApiException.class);
        assertThat(Db.str(db.one("SELECT status FROM command_target WHERE task_id=?",task),"status")).isEqualTo("SUCCESS");
    }
    @Test void wallpaperBytesAreDurableAndOnlyAssignedDevicesCanDownload() throws Exception {
        String d=enroll("ASSET-EXT","extensions.policy.desktop.v1"),other=enroll("ASSET-OTHER");
        var bytes=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(4,4,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",bytes);
        String encoded=Base64.getEncoder().encodeToString(bytes.toByteArray()),id=Db.id();var body=n(Map.of("requestId",id,"kind","LOCK_WALLPAPER","name","测试壁纸","mime","image/png","base64",encoded));
        assertThat(n(assets.save(body,null,"test-admin"))).isEqualTo(n(assets.save(body,null,"test-admin")));
        assertThatThrownBy(()->assets.deviceContent(id,d)).isInstanceOf(ApiException.class);
        String policy=n(policies.save(null,policy("desktop",d,Map.of("assistantVisible",true,"breakLock",false,"disablePasswordUnlock",true,"lockWallpaperId",id)),"test-admin")).path("id").asText();
        policies.apply(policy,n(Map.of("requestId",Db.id(),"revision",1)),"test-admin");
        assertThatThrownBy(()->assets.delete(id,"test-admin")).isInstanceOf(ApiException.class);
        assertThat(n(assets.deviceContent(id,d)).path("base64").asText()).isEqualTo(encoded);assertThatThrownBy(()->assets.deviceContent(id,other)).isInstanceOf(ApiException.class);
        var unused=n(Map.of("requestId",Db.id(),"kind","LOCK_WALLPAPER","name","待清理","mime","image/png","base64",encoded));
        String unusedId=n(assets.save(unused,null,"test-admin")).path("id").asText();assets.delete(unusedId,"test-admin");assertThatThrownBy(()->assets.content(unusedId)).isInstanceOf(ApiException.class);
    }
    @Test void profilePreferencesAreRevisionCheckedAndExpiredSecretsArePurged() {
        var p=n(access.profile("test-admin"));var body=n(Map.of("revision",0,"displayName","新名称","preferences",p.path("preferences")));
        access.profile(body,"test-admin");assertThatThrownBy(()->access.profile(body,"test-admin")).isInstanceOf(ApiException.class);
        assertThat(n(access.profile("test-admin")).path("user").path("display_name").asText()).isEqualTo("新名称");
        String d=enroll("PURGE-KEY","extensions.os.activate.v1");policies.action(n(Map.of("requestId",Db.id(),"action","OS_ACTIVATE","deviceIds",List.of(d),"parameters",Map.of("activationKey","ABCDE-FGHIJ-KLMNO-PQRST-UVWXY"))),"test-admin");
        db.update("UPDATE feature_request SET expires_at=0 WHERE action='OS_ACTIVATE'");new FeatureMaintenance(db).purgeSecrets();assertThat(db.one("SELECT secret_cipher FROM feature_request WHERE action='OS_ACTIVATE'").get("secret_cipher")).isNull();
    }
}
