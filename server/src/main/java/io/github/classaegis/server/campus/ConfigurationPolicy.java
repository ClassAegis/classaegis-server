package io.github.classaegis.server.campus;

import io.github.classaegis.server.common.ApiException;
import tools.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;

/** 首批只开放有客户端实现的配置字段；动作指令不能存入期望配置。 */
public final class ConfigurationPolicy {
    private ConfigurationPolicy() {}
    public static final Set<String> MODES=Set.of("toast","normal","marquee","typewriter","blink","fullscreen");
    public static void validate(JsonNode config,boolean patch) {
        CampusValidation.object(config,"audio","notifications");
        if(patch && config.isEmpty()) throw ApiException.invalid("empty configuration patch");
        if(config.has("audio")) {
            var audio=config.path("audio"); CampusValidation.object(audio,"volume","muted");
            if(audio.isEmpty()) throw ApiException.invalid("empty audio configuration");
            if(audio.has("volume")) CampusValidation.number(audio,"volume",0,100);
            if(audio.has("muted")) CampusValidation.bool(audio,"muted",false);
        }
        if(config.has("notifications")) {
            var n=config.path("notifications"); CampusValidation.object(n,"defaultMode","ttlSeconds","timeZone","quietHours");
            if(n.isEmpty()) throw ApiException.invalid("empty notification configuration");
            if(n.has("defaultMode") && !MODES.contains(n.path("defaultMode").asText())) throw ApiException.invalid("invalid defaultMode");
            if(n.has("ttlSeconds")) CampusValidation.number(n,"ttlSeconds",1,300);
            if(n.has("timeZone")) {
                try { ZoneId.of(CampusValidation.text(n,"timeZone",64)); } catch(DateTimeException e) { throw ApiException.invalid("invalid timeZone"); }
            }
            if(n.has("quietHours")) {
                var windows=n.path("quietHours");
                if(!windows.isArray() || windows.size()>12) throw ApiException.invalid("up to 12 quietHours allowed");
                for(var window:windows) {
                    CampusValidation.object(window,"start","end");
                    String start=CampusValidation.text(window,"start",5),end=CampusValidation.text(window,"end",5);
                    if(!start.matches("([01][0-9]|2[0-3]):[0-5][0-9]") || !end.matches("([01][0-9]|2[0-3]):[0-5][0-9]") || start.equals(end)) throw ApiException.invalid("invalid quietHours interval");
                }
            }
        }
    }
    public static Map<String,Object> merge(JsonNode before,JsonNode patch) {
        var result=new LinkedHashMap<String,Object>();
        for(String section:List.of("audio","notifications")) {
            var fields=new LinkedHashMap<String,Object>();
            if(before.path(section).isObject()) for(String key:before.path(section).propertyNames()) fields.put(key,before.path(section).get(key));
            if(patch.path(section).isObject()) for(String key:patch.path(section).propertyNames()) fields.put(key,patch.path(section).get(key));
            if(!fields.isEmpty()) result.put(section,fields);
        }
        return result;
    }
    public static boolean quiet(JsonNode config,long now) {
        var n=config.path("notifications");
        LocalTime time=Instant.ofEpochMilli(now).atZone(ZoneId.of(n.path("timeZone").asText("Asia/Shanghai"))).toLocalTime();
        for(var window:n.path("quietHours")) {
            var start=LocalTime.parse(window.path("start").asText()); var end=LocalTime.parse(window.path("end").asText());
            if(start.isBefore(end)?!time.isBefore(start)&&time.isBefore(end):!time.isBefore(start)||time.isBefore(end)) return true;
        }
        return false;
    }
}
