package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.ApiException;
import tools.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;

public final class TimetablePolicy {
    private TimetablePolicy() {}
    public record Slot(int day,String room,String teacher,int start,int end) {}
    public static int minutes(String time) {
        if(!time.matches("([01]\\d|2[0-3]):[0-5]\\d")) throw ApiException.invalid("时间应为 HH:mm");
        return LocalTime.parse(time).toSecondOfDay()/60;
    }
    public static void validate(JsonNode b,Set<String> rooms) {
        OpsSupport.text(b,"name",80);
        try { var start=LocalDate.parse(b.path("startDate").asText()); var end=LocalDate.parse(b.path("endDate").asText()); if(start.isAfter(end) || end.isAfter(start.plusYears(5))) throw new DateTimeException("dates"); ZoneId.of(b.path("zone").asText()); }
        catch(DateTimeException e) { throw ApiException.invalid("学期日期或时区无效"); }
        var profiles=b.path("profiles"); if(!profiles.isArray() || profiles.isEmpty() || profiles.size()>20) throw ApiException.invalid("请设置1—20套作息");
        Map<String,Map<String,JsonNode>> periods=new HashMap<>(); Set<String> names=new HashSet<>();
        for(var profile:profiles) {
            String id=OpsSupport.text(profile,"id",36),name=OpsSupport.text(profile,"name",40);
            if(periods.containsKey(id) || !names.add(name)) throw ApiException.invalid("作息标识或名称重复");
            var list=profile.path("periods"); if(!list.isArray() || list.isEmpty() || list.size()>16) throw ApiException.invalid("每套作息须有1—16节");
            Map<String,JsonNode> byId=new LinkedHashMap<>(); Set<String> labels=new HashSet<>(); int last=-1;
            for(var p:list) {
                String pid=OpsSupport.text(p,"id",36),label=OpsSupport.text(p,"name",20); int start=minutes(p.path("start").asText()),end=minutes(p.path("end").asText());
                if(start<last || end<=start || byId.put(pid,p)!=null || !labels.add(label)) throw ApiException.invalid("课节重复、重叠或未按时间排列"); last=end;
            }
            periods.put(id,byId);
        }
        var bindings=b.path("roomProfiles"); if(!bindings.isObject() || bindings.size()>2000) throw ApiException.invalid("教室作息关联无效");
        for(String room:bindings.propertyNames()) if(!rooms.contains(room) || !periods.containsKey(bindings.path(room).asText())) throw ApiException.invalid("教室或作息不存在");
        var lessons=b.path("lessons"); if(!lessons.isArray() || lessons.size()>5000) throw ApiException.invalid("课程上限5000条");
        Set<String> keys=new HashSet<>(); Map<String,List<Slot>> teachers=new HashMap<>();
        for(var l:lessons) {
            String room=OpsSupport.text(l,"roomId",36),pid=OpsSupport.text(l,"periodId",36); int day=OpsSupport.integer(l,"day",1,7);
            OpsSupport.text(l,"subject",30); String teacher=OpsSupport.text(l,"teacher",40,true);
            var byId=periods.get(bindings.path(room).asText()); var p=byId==null?null:byId.get(pid);
            if(!rooms.contains(room) || p==null || !keys.add(room+"|"+day+"|"+pid)) throw ApiException.invalid("课程教室/课节无效或重复排课");
            int start=minutes(p.path("start").asText()),end=minutes(p.path("end").asText());
            if(!teacher.isEmpty()) {
                var list=teachers.computeIfAbsent(day+"|"+teacher,k->new ArrayList<>());
                for(var prior:list) if(start<prior.end && end>prior.start) throw ApiException.invalid(teacher+"在同一天授课时间冲突（含不同作息）");
                list.add(new Slot(day,room,teacher,start,end));
            }
        }
    }
}
