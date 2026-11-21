package io.github.classaegis.server.operations;

import io.github.classaegis.server.command.CommandPolicy;
import io.github.classaegis.server.common.ApiException;
import tools.jackson.databind.JsonNode;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Function;
import io.github.classaegis.server.common.Db;

public final class SchedulePolicy {
    private SchedulePolicy() {}
    public static final Set<String> TYPES=Set.of("DEVICE_INFO","LOCK_SCREEN","UNLOCK_SCREEN","SET_VOLUME","REBOOT","PREFLIGHT","PLAY_BELL","PLAY_LISTENING","SHOW_COUNTDOWN");
    public static void validate(JsonNode d) {
        if(!d.isObject()) throw ApiException.invalid("计划定义无效");
        String type=OpsSupport.text(d,"type",64);
        if(!TYPES.contains(type)) throw ApiException.invalid("计划动作不受支持");
        if("PREFLIGHT".equals(type)) PreflightService.validateChecks(d.path("payload"));
        else CommandPolicy.validate(type,d.path("payload"));
        OpsSupport.integer(d,"validSeconds",30,86400);
        var ids=d.path("deviceIds"); if(!ids.isArray() || ids.isEmpty() || ids.size()>100) throw ApiException.invalid("请选择1—100台设备");
        Set<String> unique=new HashSet<>();
        for(var id:ids) if(!id.isTextual() || !id.asText().matches("[a-fA-F0-9-]{36}") || !unique.add(id.asText())) throw ApiException.invalid("设备标识重复或无效");
        var days=d.path("days"); if(!days.isArray() || days.isEmpty() || days.size()>7) throw ApiException.invalid("请选择星期");
        Set<Integer> weekdays=new HashSet<>();
        for(var day:days) if(!day.isIntegralNumber() || day.intValue()<1 || day.intValue()>7 || !weekdays.add(day.intValue())) throw ApiException.invalid("星期无效或重复");
        if(d.has("followCalendar")) OpsSupport.bool(d,"followCalendar");
        try {
            ZoneId.of(d.path("zone").asText());
            if(!d.path("time").asText().matches("([01]\\d|2[0-3]):[0-5]\\d")) throw new DateTimeException("time");
            var start=LocalDate.parse(d.path("startDate").asText()); var end=LocalDate.parse(d.path("endDate").asText());
            if(start.isAfter(end) || end.isAfter(start.plusYears(5))) throw new DateTimeException("date range");
        } catch(DateTimeException e) { throw ApiException.invalid("时区、时间或有效日期无效（最长5年）"); }
    }
    /** 严格晚于 after；夏令时缺失时段跳过，重复时段只运行较早一次。 */
    public static Long next(JsonNode d,long after) {
        return next(d,after,date->null);
    }
    public static Long next(JsonNode d,long after,Function<LocalDate,Map<String,Object>> calendar) {
        ZoneId zone=ZoneId.of(d.path("zone").asText()); LocalTime time=LocalTime.parse(d.path("time").asText());
        LocalDate start=LocalDate.parse(d.path("startDate").asText()),end=LocalDate.parse(d.path("endDate").asText());
        LocalDate date=Instant.ofEpochMilli(after).atZone(zone).toLocalDate(); if(date.isBefore(start)) date=start;
        Set<Integer> days=new HashSet<>(); d.path("days").forEach(n->days.add(n.intValue()));
        for(;!date.isAfter(end);date=date.plusDays(1)) {
            var entry=d.path("followCalendar").asBoolean(true)?calendar.apply(date):null;
            if(!matches(days,date,time,entry)) continue;
            LocalDateTime local=date.atTime(time); var offsets=zone.getRules().getValidOffsets(local);
            if(offsets.isEmpty()) continue;
            long candidate=local.toInstant(offsets.getFirst()).toEpochMilli(); if(candidate>after) return candidate;
        }
        return null;
    }

    private static boolean matches(Set<Integer> days,LocalDate date,LocalTime time,Map<String,Object> entry) {
        int weekday=date.getDayOfWeek().getValue();
        if(entry==null) return days.contains(weekday);
        return switch(Db.str(entry,"type")) {
            case "HOLIDAY" -> false;
            case "MAKEUP" -> days.contains((int)Db.num(entry,"source_day"));
            case "EXAM", "CUSTOM" -> days.contains(weekday)
                && !time.isBefore(LocalTime.parse(Db.str(entry,"start_time")))
                && time.isBefore(LocalTime.parse(Db.str(entry,"end_time")));
            default -> days.contains(weekday);
        };
    }
}
