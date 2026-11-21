package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import java.util.*;

@RestController
@RequestMapping("/api/v1/ops")
public class OperationsController {
    private final AssetService assets;private final ScheduleService schedules;private final TimetableService timetables;private final HealthService health;private final StorageService storage;private final OpsSupport o;
    public OperationsController(AssetService assets,ScheduleService schedules,TimetableService timetables,HealthService health,StorageService storage,OpsSupport o){this.assets=assets;this.schedules=schedules;this.timetables=timetables;this.health=health;this.storage=storage;this.o=o;}
    @GetMapping("/places") public Object places(){return assets.places();}
    @PostMapping("/places") public Object place(@RequestBody JsonNode b,Authentication a){return assets.savePlace(null,b,a.getName());}
    @PutMapping("/places/{id}") public Object place(@PathVariable String id,@RequestBody JsonNode b,Authentication a){return assets.savePlace(id,b,a.getName());}
    @DeleteMapping("/places/{id}") public void deletePlace(@PathVariable String id,@RequestParam long revision,Authentication a){assets.deletePlace(id,revision,a.getName());}
    @GetMapping("/assets") public Object assets(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String placeId,@RequestParam(required=false) Boolean online,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit){return assets.assets(q,placeId,online,offset,limit);}
    @GetMapping("/assets/locations") public Object locations(@RequestParam(defaultValue="") String deviceIds){return assets.locations(deviceIds);}
    @PutMapping("/assets/{id}") public Object asset(@PathVariable String id,@RequestBody JsonNode b,Authentication a){return assets.saveAsset(id,b,a.getName());}
    @PostMapping("/assets/import") public Object importAssets(@RequestBody JsonNode b,Authentication a){return assets.importAssets(b,a.getName());}
    @GetMapping("/schedules") public Object schedules(){return schedules.list();}
    @PostMapping("/schedules/preview") public Object preview(@RequestBody JsonNode b){return schedules.preview(b);}
    @PostMapping("/schedules") public Object schedule(@RequestBody JsonNode b,Authentication a){return schedules.save(null,b,a.getName());}
    @PutMapping("/schedules/{id}") public Object schedule(@PathVariable String id,@RequestBody JsonNode b,Authentication a){return schedules.save(id,b,a.getName());}
    @PostMapping("/schedules/{id}/run") public Object run(@PathVariable String id,@RequestBody JsonNode b,Authentication a){return schedules.manual(id,b.path("requestId").asText(),a.getName());}
    @GetMapping("/schedules/{id}/runs") public Object runs(@PathVariable String id,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit){return schedules.runs(id,offset,limit);}
    @GetMapping("/timetables") public Object timetables(){return timetables.list();}
    @GetMapping("/timetables/{id}") public Object timetable(@PathVariable String id){return timetables.detail(id);}
    @GetMapping("/timetables/resolve") public Object resolve(@RequestParam(required=false) String date,@RequestParam(required=false) String time,@RequestParam(defaultValue="current") String mode){return timetables.resolve(date,time,mode);}
    @PostMapping("/timetables") public Object timetable(@RequestBody JsonNode b,Authentication a){return timetables.save(null,b,a.getName());}
    @PutMapping("/timetables/{id}") public Object timetable(@PathVariable String id,@RequestBody JsonNode b,Authentication a){return timetables.save(id,b,a.getName());}
    @PostMapping("/timetables/{id}/enable") public Object enable(@PathVariable String id,@RequestBody JsonNode b,Authentication a){return timetables.enable(id,b,a.getName());}
    @DeleteMapping("/timetables/{id}") public void deleteTimetable(@PathVariable String id,@RequestParam long revision,Authentication a){timetables.delete(id,revision,a.getName());}
    @PostMapping("/timetables/{id}/import-preview") public Object importTimetable(@PathVariable String id,@RequestBody JsonNode b){return timetables.workbook(id,b);}
    @GetMapping("/timetables/{id}/workbook") public Object workbook(@PathVariable String id,@RequestParam(defaultValue="false") boolean template){
        var plan=o.json.read(o.json.write(timetables.detail(id)));List<List<String>> rows=new ArrayList<>();rows.add(List.of("教室","星期","课节","科目","授课人"));
        var places=o.db.list("SELECT id,name FROM campus_place WHERE school_id=? AND kind='ROOM'",o.school.id());
        if(!template)for(var l:plan.path("lessons")){
            String room=places.stream().filter(p->Db.str(p,"id").equals(l.path("roomId").asText())).map(p->Db.str(p,"name")).findFirst().orElse("");String period="";
            for(var p:plan.path("profiles"))if(p.path("id").asText().equals(plan.path("roomProfiles").path(l.path("roomId").asText()).asText()))for(var slot:p.path("periods"))if(slot.path("id").asText().equals(l.path("periodId").asText()))period=slot.path("name").asText();
            rows.add(List.of(room,List.of("周一","周二","周三","周四","周五","周六","周日").get(l.path("day").intValue()-1),period,l.path("subject").asText(),l.path("teacher").asText()));
        }
        return Map.of("base64",Base64.getEncoder().encodeToString(TimetableWorkbook.write(rows)),"filename",template?"timetable-template.xlsx":"timetable.xlsx");
    }
    @GetMapping("/health/issues") public Object issues(@RequestParam(defaultValue="OPEN") String state,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit){return health.issues(state,offset,limit);}
    @GetMapping("/health/issues/{id}") public Object issue(@PathVariable String id){return health.detail(id);}
    @PostMapping("/health/issues/{id}/acknowledge") public Object acknowledge(@PathVariable String id,Authentication a){return health.acknowledge(id,a.getName());}
    @PostMapping("/health/scan") public Object scan(Authentication a){return health.scan(a.getName());}
    @GetMapping("/health/scores") public Object scores(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="50") int limit){return health.scores(offset,limit);}
    @GetMapping("/storage") public Object storage(){return storage.status();}
    @PutMapping("/storage/policy") public Object policy(@RequestBody JsonNode b,Authentication a){return storage.savePolicy(b,a.getName());}
    @GetMapping("/storage/backups") public Object backups(@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit){return storage.list(offset,limit);}
    @PostMapping("/storage/backups") public Object backup(@RequestBody JsonNode b,Authentication a){return storage.enqueue(b.path("requestId").asText(),a.getName());}
    @PostMapping("/storage/backups/{id}/verify") public Object verify(@PathVariable String id,Authentication a){return storage.verify(id,a.getName());}
}
