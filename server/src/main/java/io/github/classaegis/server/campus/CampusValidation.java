package io.github.classaegis.server.campus;

import io.github.classaegis.server.common.ApiException;
import tools.jackson.databind.JsonNode;
import java.util.*;

final class CampusValidation {
    private CampusValidation() {}
    static void object(JsonNode body, String... keys) {
        if(body==null || !body.isObject()) throw ApiException.invalid("object required");
        Set<String> allowed=Set.of(keys);
        for(String key:body.propertyNames()) if(!allowed.contains(key)) throw ApiException.invalid("unknown field: "+key);
    }
    static String text(JsonNode body,String key,int max) {
        var value=body.path(key);
        if(!value.isTextual() || value.asText().isBlank() || value.asText().codePointCount(0,value.asText().length())>max || value.asText().indexOf(0)>=0)
            throw ApiException.invalid("invalid "+key);
        return value.asText();
    }
    static String uuid(JsonNode body,String key) {
        String value=text(body,key,36);
        if(!value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) throw ApiException.invalid("invalid "+key);
        return value.toLowerCase(Locale.ROOT);
    }
    static long number(JsonNode body,String key,long min,long max) {
        var value=body.path(key);
        if(!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue()<min || value.longValue()>max) throw ApiException.invalid("invalid "+key);
        return value.longValue();
    }
    static boolean bool(JsonNode body,String key,boolean fallback) {
        if(!body.has(key)) return fallback;
        if(!body.path(key).isBoolean()) throw ApiException.invalid("invalid "+key);
        return body.path(key).booleanValue();
    }
    static List<String> devices(JsonNode body) {
        var values=body.path("deviceIds");
        if(!values.isArray() || values.isEmpty() || values.size()>100) throw ApiException.invalid("1..100 deviceIds required");
        var ids=new TreeSet<String>();
        for(var value:values) {
            if(!value.isTextual() || value.asText().isBlank() || value.asText().length()>36 || !ids.add(value.asText())) throw ApiException.invalid("unique deviceIds required");
        }
        return List.copyOf(ids);
    }
    static void page(int offset,int limit) {
        if(offset<0 || limit<1 || limit>100) throw ApiException.invalid("invalid pagination");
    }
    static ApiException missing(String resource) { return new ApiException(404,"E_NOT_FOUND",resource+" not found"); }
    static ApiException conflict(String message) { return new ApiException(409,"E_VERSION_CONFLICT",message); }
}
