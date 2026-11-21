package io.github.classaegis.server.command;

import tools.jackson.databind.JsonNode;
import io.github.classaegis.server.common.ApiException;
import java.util.Set;
import java.util.Base64;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class CommandPolicy {
    private CommandPolicy() {}
    public static final int LISTENING_LIMIT=8000*2*300+44;
    private static final Set<String> EMPTY=Set.of("DEVICE_INFO","LOCK_SCREEN","UNLOCK_SCREEN","REBOOT","AV_STOP_SCAN","AV_STATUS","AV_DB_INFO","CLEAN_STOP","CLEAN_STATUS","POPUP_STATUS","PROC_USAGE_STATUS","AUDIO_LIST_DEVICES","DISPLAY_LIST","DISPLAY_EDID","DISPLAY_ADAPTERS","CAMERA_LIST");
    public static long validate(String type, JsonNode p) {
        if(p==null || !p.isObject() || p.toString().length()>65536) throw ApiException.invalid("payload must be an object up to 64KiB");
        if(EMPTY.contains(type)) return type.equals("REBOOT") ? 120000 : 30000;
        switch(type) {
            case "CACHE_RESOURCE" -> {
                if(p.size()!=2 || !p.path("sha256").asText().matches("[a-f0-9]{64}"))
                    throw ApiException.invalid("资源摘要无效");
                integer(p,"size",1,32*1024*1024);
                return 10_800_000;
            }
            case "SHUTDOWN" -> {
                if(!p.isEmpty()) throw ApiException.invalid("关机无需参数");
                return 120000;
            }
            case "PLAY_BELL" -> {
                if(p.size()!=(p.has("wav")?2:1)) throw ApiException.invalid("铃声参数无效");
                integer(p,"loops",1,10);
                if(p.has("wav")) validateBellAudio(p.path("wav"));
            }
            case "PLAY_LISTENING" -> {
                if(p.size()!=2 || !p.path("assetId").asText().matches("[a-f0-9-]{36}")
                    || !p.path("sha256").asText().matches("[a-f0-9]{64}")) throw ApiException.invalid("听力素材参数无效");
                return 330000;
            }
            case "SHOW_COUNTDOWN" -> {
                if(p.size()!=4 || !p.path("date").isTextual() || !p.path("zone").isTextual() || !p.path("title").isTextual()
                    || p.path("title").asText().isBlank() || p.path("title").asText().length()>100 || p.path("title").asText().indexOf(0)>=0)
                    throw ApiException.invalid("倒计日参数无效");
                try {
                    if(!p.path("date").asText().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw new java.time.DateTimeException("date");
                    java.time.LocalDate.parse(p.path("date").asText());
                    java.time.ZoneId.of(p.path("zone").asText());
                } catch(java.time.DateTimeException e) { throw ApiException.invalid("倒计日日期或时区无效"); }
                integer(p,"ttlSeconds",10,300);
            }
            case "SEND_MESSAGE" -> {
                if(!p.path("body").isTextual() || p.path("body").asText().isBlank() || p.path("body").asText().codePointCount(0,p.path("body").asText().length())>4000 || p.path("body").asText().indexOf(0)>=0) throw ApiException.invalid("body required, max 4000 characters");
                if(p.has("title") && (!p.path("title").isTextual() || p.path("title").asText().codePointCount(0,p.path("title").asText().length())>120 || p.path("title").asText().indexOf(0)>=0)) throw ApiException.invalid("invalid title");
                if(p.has("mode") && !io.github.classaegis.server.campus.ConfigurationPolicy.MODES.contains(p.path("mode").asText())) throw ApiException.invalid("invalid notification mode");
                if(p.has("ttlSeconds")) integer(p,"ttlSeconds",1,300);
            }
            case "MESSAGE_STATUS" -> {}
            case "MESSAGE_CLOSE" -> { if(!p.path("id").isTextual() || p.path("id").asText().length()!=36) throw ApiException.invalid("message id required"); }
            case "DIAGNOSTICS_COLLECT" -> { if(!p.path("requestId").asText().matches("[a-f0-9-]{36}")) throw ApiException.invalid("requestId required"); }
            case "SET_VOLUME" -> integer(p,"volume",0,100);
            case "AV_SCAN" -> {
                String mode=p.path("mode").asText();
                if(!Set.of("quick","full","custom").contains(mode)) throw ApiException.invalid("invalid scan mode");
                if(mode.equals("custom")) strings(p,"paths",100);
                if(p.has("on_detect") && !Set.of("report","quarantine").contains(p.path("on_detect").asText())) throw ApiException.invalid("invalid detection policy");
                return 14400000;
            }
            case "CLEAN_SCAN","CLEAN_RUN" -> { if(p.has("categories")) strings(p,"categories",32); return 3600000; }
            case "POPUP_SET_ENABLED" -> { if(!p.path("enabled").isBoolean()) throw ApiException.invalid("enabled must be boolean"); }
            case "PROC_USAGE_REPORT" -> { integer(p,"durationSeconds",1,300); return 360000; }
            default -> throw new ApiException(400,"E_UNSUPPORTED_TYPE","command type is not enabled by this SP");
        }
        return 30000;
    }
    private static void validateBellAudio(JsonNode wav) {
        if(!wav.isTextual() || wav.asText().length()>32768) throw ApiException.invalid("铃声大小上限为 24 KiB");
        try {
            validatePcmWav(Base64.getDecoder().decode(wav.asText()),24576);
        } catch(IllegalArgumentException e) {
            throw ApiException.invalid("铃声音频无效");
        }
    }
    public static void validatePcmWav(byte[] bytes,int maxBytes) {
            var header=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            if(bytes.length<=44 || bytes.length>maxBytes || bytes.length%2!=0 || header.getInt(0)!=0x46464952 // RIFF
                || header.getInt(4)!=bytes.length-8 || header.getInt(8)!=0x45564157 // WAVE
                || header.getInt(12)!=0x20746d66 || header.getInt(16)!=16 // fmt
                || header.getShort(20)!=1 || header.getShort(22)!=1 || header.getInt(24)!=8000
                || header.getInt(28)!=16000 || header.getShort(32)!=2 || header.getShort(34)!=16
                || header.getInt(36)!=0x61746164 || header.getInt(40)!=bytes.length-44) // data
                throw ApiException.invalid("铃声须为 8 kHz、16 位、单声道 PCM WAV");
    }
    private static void integer(JsonNode p,String key,int min,int max) {
        var value=p.path(key); if(!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue()<min || value.intValue()>max) throw ApiException.invalid(key+" outside allowed range");
    }
    private static void strings(JsonNode p,String key,int max) {
        var v=p.path(key); if(!v.isArray() || v.isEmpty() || v.size()>max) throw ApiException.invalid(key+" must be non-empty array");
        for(var item:v) if(!item.isTextual() || item.asText().isBlank() || item.asText().length()>1024) throw ApiException.invalid("invalid "+key);
    }
}
