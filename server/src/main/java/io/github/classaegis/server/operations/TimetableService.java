package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.audit.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;

@Service
public class TimetableService {
    private final OpsSupport o; private final AuditService audit; private final SchoolCalendar calendar;
    public TimetableService(OpsSupport o,AuditService audit,SchoolCalendar calendar) { this.o=o; this.audit=audit; this.calendar=calendar; }
    public List<Map<String,Object>> list() { return o.db.list("SELECT id,name,DATE_FORMAT(start_date,'%Y-%m-%d') AS start_date,DATE_FORMAT(end_date,'%Y-%m-%d') AS end_date,enabled,revision,updated_at,JSON_LENGTH(document,'$.profiles') AS profile_count,JSON_LENGTH(document,'$.roomProfiles') AS room_count,JSON_LENGTH(document,'$.lessons') AS lesson_count FROM timetable_plan WHERE school_id=? ORDER BY updated_at DESC,id DESC LIMIT 50",o.school.id()); }
    public Map<String,Object> detail(String id) { return view(o.row("timetable_plan",id,false)); }
    private Map<String,Object> view(Map<String,Object> row) {
        Map<String,Object> result=new LinkedHashMap<>(); var d=o.json.read(Db.str(row,"document"));
        for(String key:List.of("profiles","roomProfiles","lessons","zone")) result.put(key,d.path(key));
        result.put("id",row.get("id")); result.put("name",row.get("name")); result.put("revision",row.get("revision")); result.put("enabled",row.get("enabled"));
        result.put("startDate",row.get("start_date").toString()); result.put("endDate",row.get("end_date").toString()); return result;
    }
    private Set<String> rooms() { Set<String> ids=new HashSet<>(); for(var row:o.db.list("SELECT id FROM campus_place WHERE school_id=? AND kind='ROOM'",o.school.id())) ids.add(Db.str(row,"id")); return ids; }
    @Transactional public Object save(String id,JsonNode body,String actor) {
        o.lockSchool(); var old=id==null?null:o.row("timetable_plan",id,true); if(old!=null) OpsSupport.revision(old,body);
        if(old==null && o.db.count("SELECT COUNT(*) FROM timetable_plan WHERE school_id=?",o.school.id())>=50) throw ApiException.invalid("最多50个学期计划");
        TimetablePolicy.validate(body,rooms());
        if(old!=null && !old.get("start_date").toString().equals(body.path("startDate").asText())) throw ApiException.invalid("创建后不能修改开始日期");
        if(old!=null && Boolean.TRUE.equals(old.get("enabled")) && body.path("lessons").isEmpty()) throw ApiException.invalid("启用的课表不能清空");
        Map<String,Object> doc=new LinkedHashMap<>(); for(String key:List.of("profiles","roomProfiles","lessons","zone")) doc.put(key,body.path(key));
        if(old==null) { id=Db.id(); o.db.update("INSERT INTO timetable_plan(id,school_id,name,start_date,end_date,document,updated_at) VALUES(?,?,?,?,?,?,?)",id,o.school.id(),body.path("name").asText().strip(),body.path("startDate").asText(),body.path("endDate").asText(),o.json.write(doc),Db.now()); }
        else o.db.update("UPDATE timetable_plan SET name=?,end_date=?,document=?,revision=revision+1,updated_at=? WHERE id=?",body.path("name").asText().strip(),body.path("endDate").asText(),o.json.write(doc),Db.now(),id);
        o.db.update("DELETE FROM timetable_room WHERE plan_id=?",id);
        for(String room:body.path("roomProfiles").propertyNames()) o.db.update("INSERT INTO timetable_room(plan_id,place_id) VALUES(?,?)",id,room);
        audit.record(actor,"TIMETABLE_SAVE",id,"SUCCESS"); return detail(id);
    }
    @Transactional public Object enable(String id,JsonNode body,String actor) {
        o.lockSchool(); var row=o.row("timetable_plan",id,true); OpsSupport.revision(row,body); boolean enabled=OpsSupport.bool(body,"enabled");
        var plan=o.json.read(o.json.write(view(row))); TimetablePolicy.validate(plan,rooms());
        if(enabled && plan.path("lessons").isEmpty()) throw ApiException.invalid("请先录入课程");
        if(enabled) o.db.update("UPDATE timetable_plan SET enabled=FALSE,revision=revision+1 WHERE school_id=? AND enabled=TRUE AND id<>?",o.school.id(),id);
        o.db.update("UPDATE timetable_plan SET enabled=?,revision=revision+1,updated_at=? WHERE id=?",enabled,Db.now(),id);
        audit.record(actor,"TIMETABLE_ENABLE",id,enabled?"ENABLED":"DISABLED"); return detail(id);
    }
    @Transactional public void delete(String id,long revision,String actor) {
        o.lockSchool(); var row=o.row("timetable_plan",id,true);
        if(revision!=Db.num(row,"revision") || Boolean.TRUE.equals(row.get("enabled"))) throw new ApiException(409,"E_PLAN_IN_USE","请刷新并先停用计划");
        o.db.update("DELETE FROM timetable_room WHERE plan_id=?",id); o.db.update("DELETE FROM timetable_plan WHERE id=?",id); audit.record(actor,"TIMETABLE_DELETE",id,"SUCCESS");
    }
    public Object resolve(String date,String time,String mode) {
        if(!Set.of("current","next").contains(mode)) throw ApiException.invalid("mode无效");
        var row=o.db.one("SELECT * FROM timetable_plan WHERE school_id=? AND enabled=TRUE",o.school.id()); if(row==null) return Map.of("items",List.of());
        var d=o.json.read(Db.str(row,"document")); ZonedDateTime now=ZonedDateTime.now(ZoneId.of(d.path("zone").asText())); LocalDate day;
        try { day=date==null?now.toLocalDate():LocalDate.parse(date); } catch(DateTimeException e) { throw ApiException.invalid("日期无效"); }
        String clock=time==null?now.toLocalTime().withSecond(0).withNano(0).toString():time; int minute=TimetablePolicy.minutes(clock);
        if(day.isBefore(LocalDate.parse(row.get("start_date").toString())) || day.isAfter(LocalDate.parse(row.get("end_date").toString()))) return Map.of("items",List.of());
        var exception=calendar.on(day);
        String exceptionType=exception==null?"":Db.str(exception,"type");
        if ("HOLIDAY".equals(exceptionType)) return Map.of("date",day.toString(),"items",List.of(),"calendarType",exceptionType);
        boolean window=Set.of("EXAM","CUSTOM").contains(exceptionType);
        int windowStart=window?TimetablePolicy.minutes(Db.str(exception,"start_time")):0;
        int windowEnd=window?TimetablePolicy.minutes(Db.str(exception,"end_time")):1440;
        int lessonDay="MAKEUP".equals(exceptionType)?(int)Db.num(exception,"source_day"):day.getDayOfWeek().getValue();
        List<Object> items=new ArrayList<>();
        for(String room:d.path("roomProfiles").propertyNames()) {
            JsonNode profile=null; for(var p:d.path("profiles")) if(p.path("id").asText().equals(d.path("roomProfiles").path(room).asText())) profile=p;
            if(profile==null) continue; JsonNode chosen=null;
            for(var p:profile.path("periods")) {
                int start=TimetablePolicy.minutes(p.path("start").asText()),end=TimetablePolicy.minutes(p.path("end").asText());
                if(start<windowStart || end>windowEnd) continue;
                if(mode.equals("current") && start<=minute && minute<end || start>minute) { chosen=p; break; }
            }
              if(chosen!=null) for(var l:d.path("lessons")) if(l.path("roomId").asText().equals(room) && l.path("day").intValue()==lessonDay && l.path("periodId").asText().equals(chosen.path("id").asText())) items.add(Map.of("lesson",l,"period",chosen,"upcoming",TimetablePolicy.minutes(chosen.path("start").asText())>minute));
        }
        return Map.of("planId",row.get("id"),"planName",row.get("name"),"zone",d.path("zone").asText(),"date",day.toString(),"time",clock,
            "items",items,"calendarType",exceptionType,"scheduledRooms",d.path("roomProfiles").propertyNames());
    }
    public Object workbook(String id,JsonNode body) {
        var plan=o.json.read(o.json.write(detail(id))); if(body.path("revision").longValue()!=plan.path("revision").longValue()) throw new ApiException(409,"E_REVISION_CONFLICT","课表已修改");
        List<List<String>> rows;
        try { String base64=OpsSupport.text(body,"base64",1048576); rows=TimetableWorkbook.read(Base64.getDecoder().decode(base64)); }
        catch(IllegalArgumentException e) { throw ApiException.invalid("Excel编码无效"); }
        List<String> header=List.of("教室","星期","课节","科目","授课人"); if(rows.isEmpty() || !rows.getFirst().equals(header)) throw ApiException.invalid("模板标题应为：教室、星期、课节、科目、授课人");
        var places=o.db.list("SELECT id,name FROM campus_place WHERE school_id=? AND kind='ROOM'",o.school.id());
        List<Map<String,Object>> incoming=new ArrayList<>(); List<String> errors=new ArrayList<>(); Set<String> keys=new HashSet<>();
        for(int i=1;i<rows.size();i++) {
            var cells=rows.get(i); if(cells.stream().allMatch(String::isBlank)) continue;
            try {
                if(cells.size()!=5) throw ApiException.invalid("须有5列");
                var matches=places.stream().filter(p->Db.str(p,"name").equals(cells.get(0))).toList(); if(matches.size()!=1) throw ApiException.invalid("教室不存在或重名");
                String room=Db.str(matches.getFirst(),"id"),profile=plan.path("roomProfiles").path(room).asText(); JsonNode period=null;
                for(var p:plan.path("profiles")) if(p.path("id").asText().equals(profile)) for(var slot:p.path("periods")) if(slot.path("name").asText().equals(cells.get(2))) period=slot;
                int day=List.of("周一","周二","周三","周四","周五","周六","周日").indexOf(cells.get(1))+1;
                if(day==0 || period==null) throw ApiException.invalid("星期或教室对应课节不存在，请先保存作息关联");
                String key=room+"|"+day+"|"+period.path("id").asText(); if(!keys.add(key)) throw ApiException.invalid("导入格重复");
                incoming.add(Map.of("roomId",room,"day",day,"periodId",period.path("id").asText(),"subject",cells.get(3),"teacher",cells.get(4)));
            } catch(ApiException e) { if(errors.size()<30) errors.add("第"+(i+1)+"行："+e.getMessage()); }
        }
        List<Object> merged=new ArrayList<>(); for(var l:plan.path("lessons")) if(!keys.contains(l.path("roomId").asText()+"|"+l.path("day").intValue()+"|"+l.path("periodId").asText())) merged.add(l); merged.addAll(incoming);
        if(incoming.isEmpty()) errors.add("没有可导入课程");
        var candidate=o.json.mapper.valueToTree(detail(id)); ((tools.jackson.databind.node.ObjectNode)candidate).set("lessons",o.json.mapper.valueToTree(merged));
        if(errors.isEmpty()) try { TimetablePolicy.validate(candidate,rooms()); } catch(ApiException e) { errors.add(e.getMessage()); }
        return Map.of("rows",incoming,"mergedLessons",merged,"errors",errors,"revision",plan.path("revision").longValue());
    }
}
