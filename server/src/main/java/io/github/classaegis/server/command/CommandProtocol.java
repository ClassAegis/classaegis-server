package io.github.classaegis.server.command;

import tools.jackson.core.*;
import tools.jackson.databind.ObjectMapper;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** 与 Go encoding/json (UseNumber + SetEscapeHTML(false)) 对齐的规范化序列化。 */
public final class CommandProtocol {
    private static final ObjectMapper JSON = new ObjectMapper();
    private CommandProtocol() {}
    public static String canonicalPayload(String raw) {
        try (JsonParser parser = JSON.createParser(raw)) {
            if(parser.nextToken()!=JsonToken.START_OBJECT) throw new IllegalArgumentException("payload must be object");
            String value=value(parser);
            if(parser.nextToken()!=null) throw new IllegalArgumentException("trailing JSON");
            return value;
        } catch (JacksonException e) { throw new IllegalArgumentException("invalid JSON",e); }
    }
    private static String value(JsonParser p) throws JacksonException {
        return switch(p.currentToken()) {
            case START_OBJECT -> {
                Map<String,String> entries=new TreeMap<>((a,b)->Arrays.compareUnsigned(a.getBytes(StandardCharsets.UTF_8),b.getBytes(StandardCharsets.UTF_8)));
                while(p.nextToken()!=JsonToken.END_OBJECT) {
                    if(p.currentToken()!=JsonToken.PROPERTY_NAME) throw new IllegalArgumentException("invalid object");
                    String key=p.currentName(); p.nextToken();
                    if(entries.putIfAbsent(key,value(p))!=null) throw new IllegalArgumentException("duplicate JSON key");
                }
                var fields=new ArrayList<String>(); for(var e:entries.entrySet()) fields.add(quote(e.getKey())+":"+e.getValue());
                yield "{"+String.join(",",fields)+"}";
            }
            case START_ARRAY -> { var entries=new ArrayList<String>(); while(p.nextToken()!=JsonToken.END_ARRAY) entries.add(value(p)); yield "["+String.join(",",entries)+"]"; }
            case VALUE_STRING -> quote(p.getText());
            case VALUE_NUMBER_INT, VALUE_NUMBER_FLOAT -> p.getText();
            case VALUE_TRUE -> "true";
            case VALUE_FALSE -> "false";
            case VALUE_NULL -> "null";
            default -> throw new IllegalArgumentException("invalid payload token");
        };
    }
    private static String quote(String s) throws JacksonException {
        return JSON.writeValueAsString(s).replace("\u2028","\\u2028").replace("\u2029","\\u2029");
    }
    public static String sign(String secret,String msgId,String type,String payload,long ts) {
        try {
            String canonical=msgId+"\n"+type+"\n"+canonicalPayload(payload)+"\n"+ts;
            Mac mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch(Exception e) { throw new IllegalArgumentException("cannot sign command",e); }
    }
}
