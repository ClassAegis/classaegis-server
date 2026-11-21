package io.github.classaegis.server;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.operations.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OperationsIT extends CampusIntegrationIT {
    static final Path backupDir=keys.resolve("ops-backups"),backupKey=keys.resolve("backup.key");
    @DynamicPropertySource static void operationsProperties(DynamicPropertyRegistry r) {
        try{byte[] b=new byte[32];new java.security.SecureRandom().nextBytes(b);Files.writeString(backupKey,Base64.getEncoder().encodeToString(b));}catch(Exception e){throw new RuntimeException(e);}
        r.add("sp.storage.backup-key-file",()->backupKey.toString());r.add("sp.storage.backup-directory",()->backupDir.toString());
        r.add("sp.approvals.reboot-threshold",()->2);
    }
    @Autowired AssetService assets;@Autowired ScheduleService schedules;@Autowired TimetableService timetables;@Autowired HealthService health;@Autowired StorageService storage;
    @Autowired SchoolCalendar calendar;
    @Autowired WorkOrderService workOrders;
    @Autowired PreflightService preflight;
    @Autowired BatchApprovalService approvals;
    @Autowired ListeningAudio listeningAudio;
    @Autowired AssetLifecycleService lifecycle;
    @Autowired AutomationService automation;
    @Autowired io.github.classaegis.server.extensions.FeaturePolicyService featurePolicies;
    tools.jackson.databind.JsonNode node(Object value){return json.read(json.write(value));}
    tools.jackson.databind.JsonNode place(String name,String kind,String parent){return node(assets.savePlace(null,node(Map.of("name",name,"kind",kind,"parentId",parent)),"admin"));}
    String room(){String building=place("教学楼","BUILDING","").path("id").asText(),floor=place("一楼","FLOOR",building).path("id").asText();return place("一年级一班","ROOM",floor).path("id").asText();}
    tools.jackson.databind.JsonNode schedule(String device){return node(Map.of("name","课后锁屏","enabled",true,"definition",Map.of("type","LOCK_SCREEN","payload",Map.of(),"deviceIds",List.of(device),"validSeconds",60,"zone","Asia/Shanghai","time","18:00","days",List.of(1,2,3,4,5,6,7),"startDate","2026-01-01","endDate","2030-01-01")));}
    tools.jackson.databind.JsonNode plan(String room){return node(Map.of("name","秋季学期","startDate","2026-09-01","endDate","2027-01-31","zone","Asia/Shanghai","profiles",List.of(Map.of("id","normal","name","常规作息","periods",List.of(Map.of("id","p1","name","第一节","start","08:00","end","08:40")))),"roomProfiles",Map.of(room,"normal"),"lessons",List.of(Map.of("roomId",room,"day",1,"periodId","p1","subject","语文","teacher","林老师"))));}
    @Test void assetImportsRollbackAndProtectReferencesAndRevisions(){
        String room=room();activate("ASSET-A");String id=deviceId("ASSET-A");
        assets.saveAsset(id,node(Map.of("revision",0,"placeId",room,"assetCode","PC001","notes","讲台")),"admin");
        assertThatThrownBy(()->assets.saveAsset(id,node(Map.of("revision",0)),"admin")).isInstanceOf(ApiException.class);
        var rows=List.of(Map.of("sn","ASSET-A","revision",1,"assetCode","changed"),Map.of("sn","MISSING","revision",0));
        assertThatThrownBy(()->assets.importAssets(node(Map.of("rows",rows)),"admin")).isInstanceOf(ApiException.class);
        assertThat(Db.str(db.one("SELECT * FROM device_asset WHERE device_id=?",id),"asset_code")).isEqualTo("PC001");
        assertThatThrownBy(()->assets.deletePlace(room,1,"admin")).isInstanceOf(ApiException.class);
        assertThat(node(assets.assets("PC001",room,0,10)).path("total").intValue()).isEqualTo(1);
        assertThat(node(assets.locations(id)).get(0).path("place_id").asText()).isEqualTo(room);
        assertThat(node(assets.locations(Db.id())).size()).isZero();
        db.update("UPDATE device SET online=FALSE WHERE id=?",id);
        assertThat(node(assets.assets("",room,true,0,10)).path("total").intValue()).isZero();
        assertThat(node(assets.assets("",room,false,0,10)).path("total").intValue()).isEqualTo(1);
    }
    @Test void lifecycleAssetsPersistThroughTheApiAndKeepIndependentRevisions() throws Exception {
        activate("LIFECYCLE-A");
        String id=deviceId("LIFECYCLE-A"), room=room();
        String base="/api/v1/ops/asset-lifecycle", path=base+"/"+id;
        var admin=jwt().jwt(j->j.subject("test-admin")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
        var reader=jwt().authorities(new SimpleGrantedAuthority("ROLE_AUDITOR"));
        var profile=new HashMap<String,Object>(Map.of("revision",0,"purchasedAt","2026-03-01",
            "warrantyUntil","2028-03-01","supplier","Test supplier","cost",new java.math.BigDecimal("1234.56")));
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(get(base).param("q","LIFECYCLE-A").with(reader)).andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].revision").value(0));
        mvc.perform(put(path).with(reader).contentType("application/json").content(json.write(profile))).andExpect(status().isForbidden());
        mvc.perform(put(path).with(admin).contentType("application/json").content(json.write(profile)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1))
            .andExpect(jsonPath("$.purchased_at").value("2026-03-01"));
        assets.saveAsset(id,node(Map.of("revision",0,"placeId",room,"assetCode","ASSET-101")),"test-admin");
        mvc.perform(get(path).with(reader)).andExpect(status().isOk())
            .andExpect(jsonPath("$.profile.asset_code").value("ASSET-101"))
            .andExpect(jsonPath("$.profile.room_name").value("一年级一班"))
            .andExpect(jsonPath("$.profile.revision").value(1));
        mvc.perform(put(path).with(admin).contentType("application/json").content(json.write(profile)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("E_REVISION_CONFLICT"));
        profile.put("revision",1);
        profile.put("warrantyUntil","2025-03-01");
        mvc.perform(put(path).with(admin).contentType("application/json").content(json.write(profile))).andExpect(status().isBadRequest());
        profile.put("warrantyUntil","2028-03-01");
        profile.put("cost",new java.math.BigDecimal("12.345"));
        mvc.perform(put(path).with(admin).contentType("application/json").content(json.write(profile))).andExpect(status().isBadRequest());

        var repair=new HashMap<String,Object>(Map.of("requestId",Db.id(),"revision",1,"type","REPAIR","note","Replace cable"));
        var saved=lifecycle.record(id,node(repair),"test-admin");
        assertThat(lifecycle.record(id,node(repair),"test-admin")).isEqualTo(saved);
        repair.put("note","Different intent");
        assertThatThrownBy(()->lifecycle.record(id,node(repair),"test-admin"))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo("E_REQUEST_CONFLICT"));
        var retire=Map.of("requestId",Db.id(),"revision",2,"type","RETIRE","note","End of service");
        mvc.perform(post(path+"/events").with(admin).contentType("application/json").content(json.write(retire)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state_after").value("RETIRED"));
        assertThatThrownBy(()->lifecycle.record(id,node(Map.of("requestId",Db.id(),"revision",3,"type","RETURN","note","Invalid return")),"test-admin"))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo("E_ASSET_LIFECYCLE_STATE"));

        workOrders.create(node(Map.of("requestId",Db.id(),"deviceId",id,"title","Cable repair","description","Loose connector",
            "priority","NORMAL","photos",List.of())),"test-admin");
        mvc.perform(get(path).with(reader).param("limit","1")).andExpect(status().isOk())
            .andExpect(jsonPath("$.eventTotal").value(2)).andExpect(jsonPath("$.history[0].type").value("RETIRE"))
            .andExpect(jsonPath("$.orderTotal").value(1)).andExpect(jsonPath("$.workOrders[0].title").value("Cable repair"));
        mvc.perform(get(path).with(reader).param("limit","1").param("eventOffset","1")).andExpect(status().isOk())
            .andExpect(jsonPath("$.history[0].actor").value("Admin")).andExpect(jsonPath("$.history[0].type").value("REPAIR"));
    }

    @Test void cacheDeduplicatesAndStreamsAByteRange() throws Exception {
        var admin=jwt().jwt(j->j.subject("test-admin")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
        String files="/api/v1/ops/resource-cache/files";
        mvc.perform(put("/api/v1/ops/resource-cache/settings").with(admin).contentType("application/json")
                .content(json.write(Map.of("revision",0,"quotaMB",16,"maxMbps",100,"concurrency",4,"resume",true,
                    "start","00:00","end","00:00"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1));
        byte[] sample=new byte[65540];
        new Random(42).nextBytes(sample);
        var upload=mvc.perform(post(files).with(admin).param("name","sample.zip").contentType("application/octet-stream").content(sample))
            .andExpect(status().isOk()).andExpect(jsonPath("$.deduplicated").value(false)).andReturn();
        String hash=json.read(upload.getResponse().getContentAsString()).path("hash").asText();
        mvc.perform(post(files).with(admin).param("name","other.zip").contentType("application/octet-stream").content(sample))
            .andExpect(status().isOk()).andExpect(jsonPath("$.deduplicated").value(true));
        assertThat(db.count("SELECT COUNT(*) FROM resource_cache_chunk")).isEqualTo(2);
        mvc.perform(get(files+"/"+hash).with(admin).header("Range","bytes=65534-65537"))
            .andExpect(status().isPartialContent()).andExpect(header().string("Content-Range","bytes 65534-65537/65540"))
            .andExpect(content().bytes(Arrays.copyOfRange(sample,65534,65538)));
        mvc.perform(get(files+"/"+hash).with(admin).header("Range","bytes=99999-")).andExpect(status().isRequestedRangeNotSatisfiable());
        mvc.perform(delete(files+"/"+hash).with(admin)).andExpect(status().isOk());
        assertThat(db.count("SELECT COUNT(*) FROM resource_cache_chunk")).isZero();
    }

    @Test void batchCacheDownloadRequiresTheAssignedDeviceAndCommand() throws Exception {
        var admin=jwt().jwt(j->j.subject("test-admin")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
        var assigned=activate("CACHE-ASSIGNED");
        var other=activate("CACHE-OTHER");
        String device=deviceId("CACHE-ASSIGNED");
        db.update("UPDATE device SET capabilities=? WHERE id=?",json.write(List.of("CACHE_RESOURCE")),device);
        String path="/api/v1/ops/resource-cache/files";
        byte[] sample={1,2,3,4};
        var upload=mvc.perform(post(path).with(admin).param("name","test.bin").contentType("application/octet-stream").content(sample))
            .andExpect(status().isOk()).andReturn();
        String hash=json.read(upload.getResponse().getContentAsString()).path("hash").asText();
        mvc.perform(post(path+"/"+hash+"/distribute").with(admin).contentType("application/json")
            .content(json.write(Map.of("deviceIds",List.of(device))))).andExpect(status().isOk());
        var target=db.one("SELECT msg_id,wire FROM command_target WHERE device_id=?",device);
        assertThat(Db.str(target,"wire")).contains("CACHE_RESOURCE",hash,"sig");
        String message=Db.str(target,"msg_id");
        String uri="/api/v1/device-channel/{sn}/resource-cache/{hash}";
        mvc.perform(get(uri,"CACHE-OTHER",hash).param("messageId",message)
            .header("Authorization","Bearer "+other.get("mqttToken"))).andExpect(status().isNotFound());
        mvc.perform(get(uri,"CACHE-ASSIGNED",hash).param("messageId",message)
            .header("Authorization","Bearer "+assigned.get("mqttToken")).header("Range","bytes=2-"))
            .andExpect(status().isPartialContent()).andExpect(content().bytes(new byte[]{3,4}));
    }

    @Test void teacherCanCancelOnlyAnAuthorizedClassroomRun() throws Exception {
        activate("TEACHER-LOCK");
        String device=deviceId("TEACHER-LOCK"), room=room();
        assets.saveAsset(device,node(Map.of("placeId",room,"revision",0)),"test-admin");
        addAccount("lock-teacher","TEACHER");
        addAccount("other-teacher","TEACHER");
        String teacher=Db.id();
        db.update("INSERT INTO feature_teacher(id,school_id,user_id,name,subject,appointments,sync_enabled,updated_at) VALUES(?,?,?,?,?,'[]',FALSE,?)",
            teacher,school.id(),"lock-teacher","Teacher","Math",Db.now());
        db.update("INSERT INTO feature_grant(id,school_id,teacher_id,room_ids,actions,source,expires_at) VALUES(?,?,?,?,?,'MANUAL',?)",
            Db.id(),school.id(),teacher,json.write(List.of(room)),"[\"view\"]",Db.now()+60000);
        db.update("UPDATE device SET online=TRUE,last_seen_at=?,capabilities=?,metrics=? WHERE id=?",Db.now(),
            json.write(List.of("SEND_MESSAGE","LOCK_SCREEN")),json.write(Map.of("interactiveIdleSeconds",600)),device);
        automation.save(null,node(Map.of("name","Idle lock","enabled",true,"deviceIds",List.of(device),
            "idleMinutes",5,"delayMinutes",1,"requireNoLesson",false,"respectCalendar",false,"message","Save your work")),"test-admin");
        automation.tick();
        String id=Db.str(db.one("SELECT id FROM automation_run WHERE device_id=?",device),"id");
        var authorized=jwt().jwt(j->j.subject("lock-teacher")).authorities(new SimpleGrantedAuthority("ROLE_TEACHER"));
        var unauthorized=jwt().jwt(j->j.subject("other-teacher")).authorities(new SimpleGrantedAuthority("ROLE_TEACHER"));
        String path="/api/v1/ops/automation/teacher/runs";
        mvc.perform(get(path).with(authorized)).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get(path).with(unauthorized)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post(path+"/"+id+"/cancel").with(unauthorized)).andExpect(status().isNotFound());
        mvc.perform(post(path+"/"+id+"/cancel").with(authorized)).andExpect(status().isOk());
        assertThat(Db.str(db.one("SELECT reason FROM automation_run WHERE id=?",id),"reason")).isEqualTo("TEACHER_CANCELLED");
    }

    @Test void automationWaitsForReminderAndRespectsCancellationAndIdleChanges() {
        activate("AUTO-LOCK");
        String device=deviceId("AUTO-LOCK");
        db.update("UPDATE device SET online=TRUE,last_seen_at=?,capabilities=? WHERE id=?",Db.now(),
            json.write(List.of("SEND_MESSAGE","LOCK_SCREEN")),device);
        automation.save(null,node(Map.of("name","Idle lock","enabled",true,"deviceIds",List.of(device),
            "idleMinutes",5,"delayMinutes",1,"requireNoLesson",false,"respectCalendar",false,"message","Save your work")),"test-admin");
        automation.tick();
        assertThat(db.count("SELECT COUNT(*) FROM automation_run")).isZero();
        db.update("UPDATE device SET metrics=? WHERE id=?",json.write(Map.of("interactiveIdleSeconds",600)),device);
        automation.tick();
        automation.tick();
        assertThat(db.count("SELECT COUNT(*) FROM automation_run WHERE state='REMINDING'")).isEqualTo(1);
        db.update("UPDATE command_target SET status='SUCCESS' WHERE device_id=?",device);
        automation.tick();
        String run=Db.str(db.one("SELECT id FROM automation_run WHERE state='WAITING'"),"id");
        automation.cancel(run,"test-admin");
        automation.tick();
        assertThat(db.count("SELECT COUNT(*) FROM automation_run")).isEqualTo(1);
        db.update("UPDATE device SET metrics='{}' WHERE id=?",device);
        automation.tick();
        db.update("UPDATE device SET metrics=? WHERE id=?",json.write(Map.of("interactiveIdleSeconds",600)),device);
        automation.tick();
        db.update("UPDATE command_target SET status='SUCCESS' WHERE device_id=?",device);
        automation.tick();
        db.update("UPDATE automation_run SET due_at=? WHERE state='WAITING'",Db.now()-1000);
        automation.tick();
        automation.tick();
        assertThat(db.count("SELECT COUNT(*) FROM automation_run WHERE state='SUBMITTED'")).isEqualTo(1);
        assertThat(db.count("SELECT COUNT(*) FROM command_task WHERE type='LOCK_SCREEN'")).isEqualTo(1);
    }

    @Test void scheduleConcurrentTicksAndManualRetryCreateOnlyOneTaskPerIdentity() throws Exception {
        activate("SCHED-A");String id=node(schedules.save(null,schedule(deviceId("SCHED-A")),"admin")).path("id").asText();
        long due=Db.now()-1000;db.update("UPDATE control_schedule SET next_run_at=? WHERE id=?",due,id);
        try(var threads=Executors.newVirtualThreadPerTaskExecutor()){var a=threads.submit(()->schedules.runDue(id));var b=threads.submit(()->schedules.runDue(id));a.get();b.get();}
        assertThat(db.count("SELECT COUNT(*) FROM control_schedule_run WHERE schedule_id=?",id)).isEqualTo(1);assertThat(db.count("SELECT COUNT(*) FROM command_task")).isEqualTo(1);
        String request=Db.id();schedules.manual(id,request,"admin");schedules.manual(id,request,"admin");assertThat(db.count("SELECT COUNT(*) FROM command_task")).isEqualTo(2);
        db.update("UPDATE control_schedule SET next_run_at=? WHERE id=?",Db.now()-3600000,id);schedules.runDue(id);
        assertThat(db.count("SELECT COUNT(*) FROM control_schedule_run WHERE state='SKIPPED'")).isEqualTo(1);assertThat(db.count("SELECT COUNT(*) FROM command_task")).isEqualTo(2);
    }
    @Test void schoolHasOnlyOneActivePlanAndExcelImportIsPreviewOnly(){
        String room=room();var first=node(timetables.save(null,plan(room),"admin"));var second=node(timetables.save(null,plan(room),"admin"));
        timetables.enable(first.path("id").asText(),node(Map.of("revision",1,"enabled",true)),"admin");timetables.enable(second.path("id").asText(),node(Map.of("revision",1,"enabled",true)),"admin");
        assertThat(db.count("SELECT COUNT(*) FROM timetable_plan WHERE enabled=TRUE")).isEqualTo(1);
        String id=second.path("id").asText();var p=node(timetables.detail(id));
        String encoded=Base64.getEncoder().encodeToString(TimetableWorkbook.write(List.of(List.of("教室","星期","课节","科目","授课人"),List.of("一年级一班","周一","第一节","数学","张老师"))));
        var preview=node(timetables.workbook(id,node(Map.of("revision",p.path("revision").longValue(),"base64",encoded))));assertThat(preview.path("errors").isEmpty()).isTrue();
        assertThat(node(timetables.detail(id)).path("lessons").get(0).path("subject").asText()).isEqualTo("语文");
        assertThat(node(timetables.resolve("2026-11-16","08:10","current")).path("items").size()).isEqualTo(1);
        assertThatThrownBy(()->assets.deletePlace(room,1,"admin")).isInstanceOf(ApiException.class);
    }
    @Test void calendarChangesLessonResolutionAndChecksRevisions() {
        var timetable = node(timetables.save(null, plan(room()), "admin"));
        timetables.enable(timetable.path("id").asText(), node(Map.of("revision",1,"enabled",true)), "admin");
        var holiday = Map.of("name","放假", "type","HOLIDAY", "date","2026-11-16");
        var saved = calendar.save(null, node(holiday), "admin");
        String id = Db.str(saved, "id");
        long revision = Db.num(saved, "revision");
        assertThat(calendar.list()).hasSize(1);
        assertThat(node(timetables.resolve("2026-11-16","08:10","current")).path("items").size()).isZero();
        assertThatThrownBy(() -> calendar.save(null, node(holiday), "admin"))
            .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.code).isEqualTo("E_CALENDAR_DATE_CONFLICT"));
        calendar.save(id, node(Map.of("name","周六补周一", "type","MAKEUP", "date","2026-11-21", "sourceDay",1, "revision",revision)), "admin");
        assertThat(node(timetables.resolve("2026-11-21","08:10","current")).path("items").size()).isEqualTo(1);
        assertThatThrownBy(() -> calendar.delete(id, revision, "admin"))
            .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.code).isEqualTo("E_REVISION_CONFLICT"));
        calendar.delete(id, revision + 1, "admin");
        assertThat(calendar.list()).isEmpty();
        assertThat(node(timetables.resolve("2026-11-21","08:10","current")).path("items").size()).isZero();
    }
    @Test void workOrderRejectsUnauthorizedChangesAndPersistsFullHistory() throws Exception {
        activate("REPAIR-1");
        String reporter = "reporter-1", operator = "operator-1", auditor = "auditor-1";
        for (var member : List.of(reporter, operator, auditor))
            db.update("INSERT INTO sys_user(id,school_id,username,password_hash,display_name,role,created_at) VALUES(?,?,?,?,?,?,?)",
                member,school.id(),member,"unused",member,member.equals(auditor)?"AUDITOR":"OPERATOR",Db.now());
        var png = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",png);
        String base64 = Base64.getEncoder().encodeToString(png.toByteArray());
        var body = new LinkedHashMap<String,Object>(Map.of(
            "requestId",Db.id(),"deviceId",deviceId("REPAIR-1"),"title","Audio problem","description","No sound",
            "priority","HIGH","photos",List.of(Map.of("name","sample.png","mime","image/png","base64",base64))));
        String endpoint="/api/v1/ops/work-orders";
        mvc.perform(post(endpoint).with(jwt().jwt(t->t.subject(auditor)).authorities(new SimpleGrantedAuthority("ROLE_AUDITOR")))
            .contentType("application/json").content(json.write(body))).andExpect(status().isForbidden());
        var created = json.read(mvc.perform(post(endpoint).with(jwt().jwt(t->t.subject(reporter)).authorities(new SimpleGrantedAuthority("ROLE_OPERATOR")))
            .contentType("application/json").content(json.write(body))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String id=created.path("id").asText(), photo=created.path("photos").get(0).path("id").asText();
        assertThat(workOrders.create(node(body),reporter).get("id")).isEqualTo(id);
        body.put("title","Different problem");
        assertThatThrownBy(()->workOrders.create(node(body),reporter))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo("E_REQUEST_CONFLICT"));
        assertThat(db.count("SELECT COUNT(*) FROM work_order")).isEqualTo(1);
        assertThat(db.count("SELECT COUNT(*) FROM work_order_photo")).isEqualTo(1);
        mvc.perform(get(endpoint+"/"+id+"/photos/"+photo)).andExpect(status().isUnauthorized());
        mvc.perform(get(endpoint+"/"+id+"/photos/"+photo).with(jwt().jwt(t->t.subject(auditor)).authorities(new SimpleGrantedAuthority("ROLE_AUDITOR"))))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.base64").value(base64));
        mvc.perform(get(endpoint+"/"+Db.id()+"/photos/"+photo).with(jwt().jwt(t->t.subject(auditor)).authorities(new SimpleGrantedAuthority("ROLE_AUDITOR"))))
            .andExpect(status().isNotFound());
        assertThat(node(workOrders.list("REPAIR-1","NEW",0,20,reporter)).path("total").asInt()).isEqualTo(1);
        var assign=node(Map.of("state","ASSIGNED","revision",0,"note","Assigned","assigneeId",operator));
        assertThatThrownBy(()->workOrders.move(id,assign,reporter)).isInstanceOf(ApiException.class);
        workOrders.move(id,assign,"test-admin");
        var start=node(Map.of("state","IN_PROGRESS","revision",1,"note","Started"));
        assertThatThrownBy(()->workOrders.move(id,start,reporter)).isInstanceOf(ApiException.class);
        workOrders.move(id,start,operator);
        assertThatThrownBy(()->workOrders.move(id,start,operator))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo("E_REVISION_CONFLICT"));
        workOrders.move(id,node(Map.of("state","RESOLVED","revision",2,"note","Repaired")),operator);
        workOrders.move(id,node(Map.of("state","CLOSED","revision",3,"note","Sound restored")),reporter);
        assertThat(node(workOrders.detail(id,auditor)).path("history").size()).isEqualTo(5);
        assertThat(node(workOrders.list("","CLOSED",0,20,auditor)).path("counts").path("CLOSED").asInt()).isEqualTo(1);
    }
    @Test void teacherCanReportButCannotBrowseDevicesOrAnotherTeachersTicket() throws Exception {
        activate("TEACHER-REPAIR");
        String device=deviceId("TEACHER-REPAIR");
        addAccount("teacher-a","TEACHER");
        addAccount("teacher-b","TEACHER");
        var report=node(Map.of("requestId",Db.id(),"deviceId",device,"title","No sound",
            "description","Audio stopped","priority","NORMAL","photos",List.of()));
        String id=workOrders.create(report,"teacher-a").get("id").toString();
        String token=json.read(mvc.perform(post("/api/v1/auth/login").contentType("application/json")
            .content(json.write(Map.of("username","teacher-b","password","integration-password"))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("accessToken").asText();
        String bearer="Bearer "+token, base="/api/v1/ops/work-orders";
        mvc.perform(get("/api/v1/devices").header("Authorization",bearer)).andExpect(status().isForbidden());
        mvc.perform(get(base+"/repair-device/"+device).header("Authorization",bearer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.sn").value("TEACHER-REPAIR")).andExpect(jsonPath("$.metrics").doesNotExist());
        mvc.perform(get(base+"/"+id).header("Authorization",bearer)).andExpect(status().isNotFound());
        mvc.perform(get(base).header("Authorization",bearer)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(post(base).header("Authorization",bearer).contentType("application/json").content(report.toString()))
            .andExpect(status().isCreated());
        mvc.perform(get(base).header("Authorization",bearer)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        db.update("UPDATE sys_user SET enabled=FALSE WHERE id='teacher-b'");
        mvc.perform(get(base).header("Authorization",bearer)).andExpect(status().isForbidden());
    }

    @Test void calendarEditReplansEnabledSchedule() {
        String sn="CALENDAR-SCHEDULE";activate(sn);
        var zone=java.time.ZoneId.of("Asia/Shanghai");
        var tomorrow=java.time.LocalDate.now(zone).plusDays(1);
        long expected=tomorrow.atTime(18,0).atZone(zone).toInstant().toEpochMilli();
        var definition=Map.of("type","DEVICE_INFO","payload",Map.of(),"deviceIds",List.of(deviceId(sn)),
            "validSeconds",60,"zone",zone.toString(),"time","18:00","days",List.of(tomorrow.getDayOfWeek().getValue()),
            "startDate",tomorrow.toString(),"endDate",tomorrow.plusDays(8).toString());
        var schedule=node(schedules.save(null,node(Map.of("name","Calendar","enabled",true,"definition",definition)),"test-admin"));
        String id=schedule.path("id").asText();
        assertThat(schedule.path("next_run_at").asLong()).isEqualTo(expected);
        var holiday=calendar.save(null,node(Map.of("date",tomorrow.toString(),"type","HOLIDAY","name","Holiday")),"test-admin");
        assertThat(Db.num(db.one("SELECT next_run_at FROM control_schedule WHERE id=?",id),"next_run_at")).isGreaterThan(expected);
        calendar.delete(Db.str(holiday,"id"),Db.num(holiday,"revision"),"test-admin");
        assertThat(Db.num(db.one("SELECT next_run_at FROM control_schedule WHERE id=?",id),"next_run_at")).isEqualTo(expected);
    }

    @Test void preflightUsesReceiptsAndConvertsFindingsIntoWorkOrders() {
        activate("PROBE-1");
        String device=deviceId("PROBE-1");
        db.update("UPDATE device SET online=TRUE,last_seen_at=? WHERE id=?",Db.now(),device);
        var body=node(Map.of("requestId",Db.id(),"deviceIds",List.of(device),"network",false,"audio",true,
            "disk",true,"client",true,"diskMin",5,"latencyMax",10000));
        var started=node(preflight.start(body,"test-admin"));
        String id=started.path("id").asText();
        assertThat(started.path("results").get(0).path("state").asText()).isEqualTo("PENDING");
        assertThat(preflight.start(body,"test-admin").get("id")).isEqualTo(id);
        for(var task:db.list("SELECT t.msg_id,k.type FROM command_target t JOIN command_task k ON k.id=t.task_id")) {
            var result="DEVICE_INFO".equals(task.get("type"))
                ? Map.of("disks",List.of(Map.of("deviceId","C:","freeSpace",1)))
                : Map.of("devices",List.of(Map.of("status","OK")));
            commands.receipt("PROBE-1",node(Map.of("msgId",task.get("msg_id"),"status","SUCCESS","ts",Db.now(),"result",result)));
        }
        assertThat(node(preflight.detail(id)).path("results").get(0).path("state").asText()).isEqualTo("ATTENTION");
        var report=node(Map.of("requestId",Db.id(),"deviceId",device));
        preflight.report(id,report,"test-admin");
        preflight.report(id,report,"test-admin");
        assertThat(db.count("SELECT COUNT(*) FROM work_order WHERE device_id=?",device)).isEqualTo(1);
    }

    @Test void scheduledPreflightLinksSinglePersistentRun() {
        activate("PROBE-SCHEDULE");
        var body=(tools.jackson.databind.node.ObjectNode)schedule(deviceId("PROBE-SCHEDULE"));
        var definition=(tools.jackson.databind.node.ObjectNode)body.path("definition");
        definition.put("type","PREFLIGHT");
        definition.set("payload",node(Map.of("network",false,"audio",false,"disk",false,"client",true,"diskMin",5,"latencyMax",10000)));
        String id=node(schedules.save(null,body,"test-admin")).path("id").asText();
        db.update("UPDATE control_schedule SET next_run_at=? WHERE id=?",Db.now()-1000,id);
        schedules.runDue(id);
        schedules.runDue(id);
        assertThat(db.count("SELECT COUNT(*) FROM preflight_run")).isEqualTo(1);
        assertThat(db.count("SELECT COUNT(*) FROM control_schedule_run WHERE schedule_id=? AND preflight_run_id IS NOT NULL",id)).isEqualTo(1);
    }

    @Test void batchRebootRequiresAnotherAdministratorAndExecutesOnce() {
        activate("BATCH-1");activate("BATCH-2");
        var targets=List.of(deviceId("BATCH-1"),deviceId("BATCH-2"));
        assertThatThrownBy(()->commands.create(targets,"REBOOT",node(Map.of()),Db.now()+60000,"test-admin",null,null,true))
            .isInstanceOfSatisfying(ApiException.class,error->assertThat(error.code).isEqualTo("E_APPROVAL_REQUIRED"));
        addAccount("review-admin","ADMIN");
        var body=node(Map.of("requestId",Db.id(),"deviceIds",targets,"reason","Maintenance","expiresHours",1));
        String id=node(approvals.request(body,"test-admin")).path("id").asText();
        assertThat(node(approvals.request(body,"test-admin")).path("id").asText()).isEqualTo(id);
        var decision=node(Map.of("state","APPROVED","note","Reviewed"));
        assertThatThrownBy(()->approvals.review(id,decision,"test-admin")).isInstanceOf(ApiException.class);
        assertThat(db.count("SELECT COUNT(*) FROM command_task")).isZero();
        var approved=node(approvals.review(id,decision,"review-admin"));
        assertThat(approved.path("task_id").asText()).isNotBlank();
        assertThat(node(approvals.review(id,decision,"review-admin")).path("task_id").asText()).isEqualTo(approved.path("task_id").asText());
        assertThat(db.count("SELECT COUNT(*) FROM command_task")).isEqualTo(1);
        assertThat(db.count("SELECT COUNT(*) FROM command_target WHERE dispatch_allowed=TRUE")).isEqualTo(2);
    }

    private void addAccount(String id,String role) {
        db.update("INSERT INTO sys_user(id,school_id,username,password_hash,display_name,role,created_at) VALUES(?,?,?,?,?,?,?)",
            id,school.id(),id,passwords.encode("integration-password"),id,role,Db.now());
    }

    @Test void shutdownIsGatedAndBellUsesTheScheduledDeadline() {
        activate("BELL-POWER");
        String device=deviceId("BELL-POWER");
        db.update("UPDATE device SET capabilities=? WHERE id=?",json.write(List.of("SHUTDOWN","PLAY_BELL","PLAY_BELL_WAV")),device);
        assertThatThrownBy(()->commands.create(List.of(device),"SHUTDOWN",node(Map.of()),Db.now()+60000,"test-admin",null,null,true))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo("E_APPROVAL_REQUIRED"));
        addAccount("power-reviewer","ADMIN");
        String approval=node(approvals.request(node(Map.of("action","SHUTDOWN","requestId",Db.id(),"deviceIds",List.of(device),
            "reason","Maintenance","expiresHours",1)),"test-admin")).path("id").asText();
        var review=node(Map.of("state","APPROVED","note","Reviewed"));
        String task=node(approvals.review(approval,review,"power-reviewer")).path("task_id").asText();
        assertThat(Db.str(db.one("SELECT type FROM command_task WHERE id=?",task),"type")).isEqualTo("SHUTDOWN");
        assertThatThrownBy(()->commands.create(List.of(device),"PLAY_BELL",node(Map.of("loops",1)),
            Db.now()+30000,"test-admin",null,null,true))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo("E_CLASSROOM_COMMAND_CONFLICT"));
        db.update("UPDATE command_target SET status='SUCCESS' WHERE task_id=?",task);
        var body=(tools.jackson.databind.node.ObjectNode)schedule(device);
        var definition=(tools.jackson.databind.node.ObjectNode)body.path("definition");
        definition.put("type","PLAY_BELL");
        String wav=Base64.getEncoder().encodeToString(java.util.HexFormat.of().parseHex(
            "524946462600000057415645666d74201000000001000100401f0000803e00000200100064617461020000000000"));
        assertThatThrownBy(()->io.github.classaegis.server.command.CommandPolicy.validate("PLAY_BELL",node(Map.of("loops",2,"wav","AAAA"))))
            .isInstanceOf(ApiException.class);
        definition.set("payload",node(Map.of("loops",2,"wav",wav)));
        String id=node(schedules.save(null,body,"test-admin")).path("id").asText();
        long due=Db.now()-1000;
        db.update("UPDATE control_schedule SET next_run_at=? WHERE id=?",due,id);
        schedules.runDue(id);
        var wire=db.one("SELECT t.wire FROM command_target t JOIN command_task k ON k.id=t.task_id WHERE k.type='PLAY_BELL'");
        assertThat(json.read(Db.str(wire,"wire")).path("payload").path("expiresAt").asLong()).isEqualTo(due+30000);
        assertThat(json.read(Db.str(wire,"wire")).path("payload").path("wav").asText()).isEqualTo(wav);
        db.update("UPDATE control_schedule SET next_run_at=? WHERE id=?",Db.now()-31000,id);
        schedules.runDue(id);
        assertThat(db.count("SELECT COUNT(*) FROM command_task WHERE type='PLAY_BELL'")).isEqualTo(1);
        assertThat(db.count("SELECT COUNT(*) FROM control_schedule_run WHERE schedule_id=? AND state='SKIPPED'",id)).isEqualTo(1);
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="SP_WINDOWS_TEACHING",matches="true")
    void realWindowsCoreRunsTeachingMediaAndPreflight() throws Exception {
        String sn="WINDOWS-TEACHING";
        var credentials=activate(sn);
        String device=deviceId(sn);
        var kinds=List.of("PLAY_BELL","PLAY_LISTENING","SHOW_COUNTDOWN","DEVICE_INFO","AUDIO_LIST_DEVICES");
        devices.heartbeat(sn,node(Map.of("sn",sn,"capabilities",kinds,"metrics",Map.of())));
        byte[] tone=new byte[3244];
        byte[] header=java.util.HexFormat.of().parseHex("524946462600000057415645666d74201000000001000100401f0000803e0000020010006461746102000000");
        System.arraycopy(header,0,tone,0,header.length);
        var pcm=java.nio.ByteBuffer.wrap(tone).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        pcm.putInt(4,tone.length-8).putInt(40,tone.length-44);
        for(int i=0;i<1600;i++) pcm.putShort(44+i*2,(short)(1200*Math.sin(2*Math.PI*440*i/8000)));
        var asset=node(listeningAudio.save("acceptance.wav",tone,"test-admin"));
        long expires=Db.now()+120000;
        commands.create(List.of(device),"PLAY_LISTENING",node(Map.of("assetId",asset.path("id").asText(),
            "sha256",asset.path("sha256").asText())),expires,"test-admin",null,null,true);
        commands.create(List.of(device),"PLAY_BELL",node(Map.of("loops",1)),expires,"test-admin",null,null,true);
        commands.create(List.of(device),"SHOW_COUNTDOWN",node(Map.of("title","ClassAegis acceptance",
            "date",java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).plusDays(1).toString(),
            "zone","Asia/Shanghai","ttlSeconds",10)),expires,"test-admin",null,null,true);
        var check=node(preflight.start(node(Map.of("requestId",Db.id(),"deviceIds",List.of(device),
            "network",true,"audio",true,"disk",true,"client",true,"diskMin",1,"latencyMax",120000)),"test-admin"));
        var service=Path.of("../../classaegis-service").toAbsolutePath().normalize();
        var receiptFile=Files.createTempFile("windows-teaching-receipts-",".json");
        var goLog=Path.of("target/windows-teaching-go.log").toAbsolutePath();
        var process=new ProcessBuilder("go","test","./internal/core","-run","^TestLiveWindowsTeaching$","-count=1","-v").directory(service.toFile());
        var env=process.environment();
        var port=context.getEnvironment().getRequiredProperty("local.server.port");
        env.put("SP_WINDOWS_TEACHING_URL","http://127.0.0.1:"+port+"/api/v1");
        env.put("SP_CAMPUS_SN",sn);
        env.put("SP_CAMPUS_DEVICE_SECRET",credentials.get("deviceSecret").toString());
        env.put("SP_CAMPUS_MQTT_TOKEN",credentials.get("mqttToken").toString());
        env.put("SP_CAMPUS_RECEIPTS",receiptFile.toString());
        env.put("GOCACHE",service.resolve("../.tools/go-cache").normalize().toString());
        env.put("GOMODCACHE",service.resolve(".gomodcache").toString());
        Process child=process.redirectErrorStream(true).redirectOutput(goLog.toFile()).start();
        try {
            assertThat(child.waitFor(100,TimeUnit.SECONDS)).as("Windows Core completed").isTrue();
            assertThat(child.exitValue()).withFailMessage(Files.readString(goLog)).isZero();
            for(var receipt:json.read(Files.readString(receiptFile))) commands.receipt(sn,json.read(receipt.asText()));
        } finally {
            if(child.isAlive()) child.destroyForcibly();
            Files.deleteIfExists(receiptFile);
        }
        var statuses=db.list("SELECT k.type,t.status,t.error FROM command_task k JOIN command_target t ON t.task_id=k.id WHERE t.device_id=? ORDER BY t.seq",device);
        assertThat(statuses).hasSize(5).allSatisfy(row->assertThat(Db.str(row,"status")).as("%s %s",row.get("type"),row.get("error")).isEqualTo("SUCCESS"));
        var result=node(preflight.detail(check.path("id").asText())).path("results").get(0);
        assertThat(result.path("state").asText()).as("Real Windows preflight result: %s",result.path("issues")).isIn("PASS","ATTENTION");
        System.out.println("Windows preflight final state="+result.path("state").asText()+" issues="+result.path("issues"));
    }

    @Test void listeningAudioDownloadIsBoundToTheSignedTarget() throws Exception {
        var credentials=activate("LISTENING-A");
        var other=activate("LISTENING-B");
        String device=deviceId("LISTENING-A");
        db.update("UPDATE device SET capabilities=? WHERE id=?",json.write(List.of("PLAY_LISTENING")),device);
        byte[] wav=new byte[1100044];
        byte[] header=java.util.HexFormat.of().parseHex("524946462600000057415645666d74201000000001000100401f0000803e0000020010006461746102000000");
        System.arraycopy(header,0,wav,0,header.length);
        java.nio.ByteBuffer.wrap(wav).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(4,wav.length-8).putInt(40,wav.length-44);
        var saved=json.read(mvc.perform(post("/api/v1/ops/listening-audio").param("name","test.wav")
            .with(jwt().jwt(t->t.subject("test-admin")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
            .contentType("audio/wav").content(wav)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String asset=saved.path("id").asText(), digest=saved.path("sha256").asText();
        assertThat(node(listeningAudio.save("duplicate.wav",wav,"test-admin")).path("id").asText()).isEqualTo(asset);
        var task=node(commands.create(List.of(device),"PLAY_LISTENING",node(Map.of("assetId",asset,"sha256",digest)),
            Db.now()+30000,"test-admin",null,null,true));
        String message=task.path("targets").get(0).path("msgId").asText();
        String endpoint="/api/v1/device-channel/{sn}/listening-audio/{id}";
        mvc.perform(get(endpoint,"LISTENING-A",asset).param("messageId",message)
            .header("Authorization","Bearer "+credentials.get("mqttToken"))).andExpect(status().isOk()).andExpect(content().bytes(wav));
        mvc.perform(get(endpoint,"LISTENING-B",asset).param("messageId",message)
            .header("Authorization","Bearer "+other.get("mqttToken"))).andExpect(status().isForbidden());
    }

    @Test void extensionApprovalBindsPolicyRevisionAndSoftwareTargets() {
        activate("EXT-APPROVAL-A");activate("EXT-APPROVAL-B");
        var ids=List.of(deviceId("EXT-APPROVAL-A"),deviceId("EXT-APPROVAL-B"));
        addAccount("extension-reviewer","ADMIN");
        for(String id:ids) {
            db.update("UPDATE device SET capabilities=? WHERE id=?",json.write(List.of(
                "extensions.policy.desktop.v1","extensions.software.uninstall.v1")),id);
            db.update("""
                INSERT INTO feature_inventory(device_id,school_id,report_id,generation_at,platform,os_version,license_status,apps)
                VALUES(?,?,?,?,'Windows','test','UNKNOWN','[{"appId":"test.app"}]')
                """,id,school.id(),Db.id(),Db.now());
        }
        db.update("""
            INSERT INTO feature_policy(id,school_id,feature,name,enabled,config,device_ids,updated_at,updated_by)
            VALUES(?,?,'software','Maintenance',TRUE,'{"allowUninstall":true}',?,?,'test-admin')
            """,Db.id(),school.id(),json.write(ids),Db.now());
        var config=Map.of("assistantVisible",true,"breakLock",true,"disablePasswordUnlock",true,"lockWallpaperId","");
        var draft=Map.of("name","Desktop","feature","desktop","enabled",true,"deviceIds",ids,"config",config,"revision",1);
        String policyId=node(featurePolicies.save(null,node(draft),"test-admin")).path("id").asText();
        var parameters=Map.of("policyId",policyId,"revision",1);
        var decision=node(Map.of("state","APPROVED","note","Reviewed"));
        assertThatThrownBy(()->featurePolicies.apply(policyId,node(Map.of("revision",1,"requestId",Db.id())),"test-admin"))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo("E_APPROVAL_REQUIRED"));
        String approval=node(approvals.request(node(Map.of("action","FEATURE_POLICY_APPLY","parameters",parameters,
            "requestId",Db.id(),"reason","Desktop settings","expiresHours",1)),"test-admin")).path("id").asText();
        assertThat(node(approvals.review(approval,decision,"extension-reviewer")).path("task_id").asText()).isNotBlank();
        assertThat(Db.num(db.one("SELECT queued_revision FROM feature_policy WHERE id=?",policyId),"queued_revision")).isEqualTo(1);
        String stale=node(approvals.request(node(Map.of("action","FEATURE_POLICY_APPLY","parameters",parameters,
            "requestId",Db.id(),"reason","Old revision","expiresHours",1)),"test-admin")).path("id").asText();
        featurePolicies.save(policyId,node(draft),"test-admin");
        assertThatThrownBy(()->approvals.review(stale,decision,"extension-reviewer")).isInstanceOf(ApiException.class);
        assertThat(Db.str(db.one("SELECT state FROM batch_approval WHERE id=?",stale),"state")).isEqualTo("PENDING");
        var uninstall=Map.of("appId","test.app");
        assertThatThrownBy(()->featurePolicies.action(node(Map.of("action","SOFTWARE_UNINSTALL",
            "requestId",Db.id(),"deviceIds",ids,"parameters",uninstall)),"test-admin"))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.code).isEqualTo("E_APPROVAL_REQUIRED"));
        String removal=node(approvals.request(node(Map.of("action","SOFTWARE_UNINSTALL","parameters",uninstall,
            "requestId",Db.id(),"deviceIds",ids,"reason","Old app","expiresHours",1)),"test-admin")).path("id").asText();
        var approved=node(approvals.review(removal,decision,"extension-reviewer"));
        assertThat(approved.path("task_id").asText()).isNotBlank();
        assertThat(db.count("SELECT COUNT(*) FROM command_target WHERE task_id=?",approved.path("task_id").asText())).isEqualTo(2);
    }

    @Test void healthAcknowledgementSurvivesScansAndRecoveryAddsHistory(){
        activate("HEALTH-A");String device=deviceId("HEALTH-A");db.update("UPDATE device SET online=TRUE,last_seen_at=?,metrics=? WHERE id=?",Db.now(),"{\"storageFreeMB\":100}",device);
        health.scan("admin");String issue=Db.str(db.one("SELECT * FROM health_issue WHERE rule_code='LOW_DISK'"),"id");health.acknowledge(issue,"admin");health.scan("admin");
        assertThat(Db.str(db.one("SELECT * FROM health_issue WHERE id=?",issue),"state")).isEqualTo("ACKNOWLEDGED");
        db.update("UPDATE device SET online=FALSE WHERE id=?",device);health.scan("admin");assertThat(Db.str(db.one("SELECT * FROM health_issue WHERE id=?",issue),"state")).isEqualTo("ACKNOWLEDGED");
        db.update("UPDATE device SET online=TRUE,last_seen_at=?,metrics=? WHERE id=?",Db.now(),"{\"storageFreeMB\":4096}",device);health.scan("admin");
        assertThat(Db.str(db.one("SELECT * FROM health_issue WHERE id=?",issue),"state")).isEqualTo("RESOLVED");assertThat(db.count("SELECT COUNT(*) FROM health_issue_event WHERE issue_id=?",issue)).isEqualTo(3);
    }
    @Test void backupIsEncryptedResumableAndDetectsTampering() throws Exception {
        activate("BACKUP-A");room();String req=Db.id();var backup=node(storage.enqueue(req,"admin"));String id=backup.path("id").asText();assertThat(node(storage.enqueue(req,"admin")).path("id").asText()).isEqualTo(id);
        storage.work();var saved=db.one("SELECT * FROM local_backup WHERE id=?",id);assertThat(Db.str(saved,"state")).isEqualTo("COMPLETED");
        assertThat(node(storage.verify(id,"admin")).path("verified").asBoolean()).isTrue();Path file=backupDir.resolve(id+".caeb");byte[] bytes=Files.readAllBytes(file);
        assertThat(new String(bytes,java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("BACKUP-A");bytes[bytes.length/2]^=1;Files.write(file,bytes);
        assertThatThrownBy(()->storage.verify(id,"admin")).isInstanceOf(ApiException.class);
        String interrupted=node(storage.enqueue(Db.id(),"admin")).path("id").asText();db.update("UPDATE local_backup SET state='RUNNING' WHERE id=?",interrupted);storage.interrupted();assertThat(Db.str(db.one("SELECT * FROM local_backup WHERE id=?",interrupted),"error_code")).isEqualTo("E_BACKUP_INTERRUPTED");
    }
    @Test void newOperationsEnforceRolesAndRejectOversizeBodies() throws Exception {
        var reader=jwt().authorities(new SimpleGrantedAuthority("ROLE_AUDITOR"));var operator=jwt().authorities(new SimpleGrantedAuthority("ROLE_OPERATOR"));
        mvc.perform(get("/api/v1/ops/places")).andExpect(status().isUnauthorized());mvc.perform(get("/api/v1/ops/places").with(reader)).andExpect(status().isOk());
        for(String path:List.of("/places","/schedules","/timetables","/health/scan","/assets/import"))mvc.perform(post("/api/v1/ops"+path).with(reader).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/ops/storage").with(operator)).andExpect(status().isForbidden());mvc.perform(post("/api/v1/ops/places").with(operator).contentType("application/json").content(" ".repeat(1048577))).andExpect(status().isPayloadTooLarge());
    }
    @Test @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="SP_TEST_ALLOW_RESTORE_DATABASE",matches="true")
    void encryptedSnapshotRestoresIntoSeparateEmptyMysqlAndRefusesOverwrite() throws Exception {
        String room=room();var plan=node(timetables.save(null,plan(room),"admin"));timetables.enable(plan.path("id").asText(),node(Map.of("revision",1,"enabled",true)),"admin");
        // 刻意令子节点UUID排在父节点之前，保证恢复测试能检测无序快照回归。
        String campusSchool=Db.str(db.one("SELECT school_id FROM campus_place WHERE id=?",room),"school_id");
        String orderedBuilding="ffffffff-ffff-4fff-8fff-ffffffffffff",orderedFloor="88888888-8888-4888-8888-888888888888",orderedRoom="00000000-0000-4000-8000-000000000000";
        db.update("INSERT INTO campus_place(id,school_id,kind,name) VALUES(?,?,'BUILDING','逆序测试楼')",orderedBuilding,campusSchool);
        db.update("INSERT INTO campus_place(id,school_id,parent_id,kind,name) VALUES(?,?,?,'FLOOR','逆序测试层')",orderedFloor,campusSchool,orderedBuilding);
        db.update("INSERT INTO campus_place(id,school_id,parent_id,kind,name) VALUES(?,?,?,'ROOM','逆序测试教室')",orderedRoom,campusSchool,orderedFloor);
        // 随机内容压缩后仍超过一个加密块，验证分块认证和流式恢复。
        for(int i=0;i<6;i++){String sn="RESTORE-"+i;activate(sn);byte[] data=new byte[18000];new java.security.SecureRandom().nextBytes(data);db.update("UPDATE device SET metrics=? WHERE sn=?",json.write(Map.of("sample",Base64.getEncoder().encodeToString(data))),sn);}
        String asset=deviceId("RESTORE-0");
        lifecycle.save(asset,node(Map.of("revision",0,"purchasedAt","2026-01-01","cost",42)),"test-admin");
        lifecycle.record(asset,node(Map.of("requestId",Db.id(),"revision",1,"type","PART","note","Replaced adapter")),"test-admin");
        String id=node(storage.enqueue(Db.id(),"admin")).path("id").asText();storage.work();assertThat(Db.str(db.one("SELECT state FROM local_backup WHERE id=?",id),"state")).isEqualTo("COMPLETED");
        assertThat(Files.size(backupDir.resolve(id+".caeb"))).isGreaterThan(65536);
        String database="sp_ops_restore_"+Db.id().replace("-","")+"_test";
        // 名称完全由本测试生成，绝不清理调用者指定的数据库。
        db.jdbc.execute("CREATE DATABASE `"+database+"` CHARACTER SET utf8mb4");
        String base=System.getenv("SP_TEST_DB_URL"),url=base.substring(0,base.indexOf('/',"jdbc:mysql://".length())+1)+database;
        Map<String,String> env=Map.of("SP_RESTORE_DB_URL",url,"SP_RESTORE_DB_USER",System.getenv().getOrDefault("SP_TEST_DB_USER","root"),"SP_RESTORE_DB_PASSWORD",System.getenv().getOrDefault("SP_TEST_DB_PASSWORD",""),"SP_RESTORE_FILE",backupDir.resolve(id+".caeb").toString(),"SP_BACKUP_KEY_FILE",backupKey.toString());
        try {
            BackupRestoreTool.prepare(env);BackupRestoreTool.run(env);
            try(var connection=java.sql.DriverManager.getConnection(url,env.get("SP_RESTORE_DB_USER"),env.get("SP_RESTORE_DB_PASSWORD"));var statement=connection.createStatement()){
                try(var result=statement.executeQuery("SELECT COUNT(*) FROM device")){result.next();assertThat(result.getLong(1)).isEqualTo(6);}
                try(var result=statement.executeQuery("SELECT COUNT(*) FROM timetable_plan WHERE enabled=TRUE")){result.next();assertThat(result.getLong(1)).isEqualTo(1);}
                try(var result=statement.executeQuery("SELECT COUNT(*) FROM campus_place")){result.next();assertThat(result.getLong(1)).isEqualTo(6);}
                try(var result=statement.executeQuery("SELECT metrics FROM device WHERE sn='RESTORE-0'")){result.next();assertThat(result.getString(1)).isEqualTo(Db.str(db.one("SELECT metrics FROM device WHERE sn='RESTORE-0'"),"metrics"));}
                try(var result=statement.executeQuery("SELECT a.purchased_at,e.note FROM device_asset a JOIN device_asset_event e ON a.device_id=e.device_id")) {
                    assertThat(result.next()).isTrue();
                    assertThat(result.getString(1)).isEqualTo("2026-01-01");
                    assertThat(result.getString(2)).isEqualTo("Replaced adapter");
                }
            }
            assertThatThrownBy(()->BackupRestoreTool.run(env)).isInstanceOf(IllegalStateException.class).hasMessageContaining("empty business tables");
        } finally {db.jdbc.execute("DROP DATABASE `"+database+"`");}
    }
    @Test void crossSchoolPlacesAndDevicesCannotBeAssignedOrScheduled() {
        String other=Db.id(),place=Db.id();db.update("INSERT INTO school(id,code,name,created_at) VALUES(?,?,?,?)",other,"other-"+other,"other",Db.now());
        db.update("INSERT INTO campus_place(id,school_id,kind,name) VALUES(?,?,'BUILDING','other')",place,other);
        try {
            assertThatThrownBy(()->assets.savePlace(null,node(Map.of("name","foreign","kind","FLOOR","parentId",place)),"admin")).isInstanceOf(ApiException.class);
            assertThatThrownBy(()->schedules.save(null,schedule(Db.id()),"admin")).isInstanceOf(ApiException.class);
        } finally {db.update("DELETE FROM campus_place WHERE id=?",place);db.update("DELETE FROM school WHERE id=?",other);}
    }
}
