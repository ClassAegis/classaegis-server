package io.github.classaegis.server.extensions;

import io.github.classaegis.server.common.ApiException;
import io.github.classaegis.server.operations.OpsSupport;
import tools.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;

/** 所有策略与签名指令共用同一校验入口，拒绝未声明字段和任意脚本。 */
public final class FeatureSchema {
    private FeatureSchema() {}
    public static final Map<String,String> FEATURES = Map.of(
        "desktop","桌面与课堂锁屏", "exit","宣传退出认证", "popup","高级弹窗拦截",
        "software","软件维护", "risk","AI风险与通知", "eyecare","护眼与休息", "usb","USB提醒", "network","网络探测目标");
    public static final Set<String> ACTIONS = Set.of("SOFTWARE_INVENTORY","SOFTWARE_UNINSTALL","SOFTWARE_DISABLE","OS_ACTIVATE","NETWORK_PROBE","POPUP_PICK_WINDOW");
    public static final Set<String> CATEGORIES = Set.of("sexual","violence","weapons","drugs","gambling","game","extremism","self-harm","fraud","other");
    public static void object(JsonNode b, String... keys) {
        if(b==null || !b.isObject()) throw ApiException.invalid("必须是对象");
        Set<String> allowed=new HashSet<>(List.of(keys));
        for(String key:b.propertyNames()) if(!allowed.contains(key)) throw ApiException.invalid("不支持字段: "+key);
    }
    public static String text(JsonNode b,String k,int max) { return OpsSupport.text(b,k,max); }
    public static String optional(JsonNode b,String k,int max) { return OpsSupport.text(b,k,max,true); }
    public static int integer(JsonNode b,String k,int min,int max) { return OpsSupport.integer(b,k,min,max); }
    public static boolean bool(JsonNode b,String k) { return OpsSupport.bool(b,k); }
    public static long number(JsonNode b,String k,long min,long max) {
        var n=b.path(k); if(!n.isIntegralNumber() || !n.canConvertToLong() || n.longValue()<min || n.longValue()>max) throw ApiException.invalid(k+" 超出范围"); return n.longValue();
    }
    public static double decimal(JsonNode b,String k,double min,double max) {
        var n=b.path(k); double v=n.asDouble(Double.NaN);
        if(!n.isNumber() || !Double.isFinite(v) || v<min || v>max) throw ApiException.invalid(k+" 超出范围"); return v;
    }
    public static String choice(JsonNode b,String k,Set<String> choices) {
        String s=text(b,k,100); if(!choices.contains(s)) throw ApiException.invalid(k+" 选项无效"); return s;
    }
    public static List<String> strings(JsonNode b,String key,int max,int length,boolean empty) {
        var array=b.path(key); if(!array.isArray() || array.size()>max || (!empty && array.isEmpty())) throw ApiException.invalid(key+" 数量无效");
        var result=new ArrayList<String>(); for(var n:array) {
            if(!n.isTextual() || n.asText().isBlank() || n.asText().length()>length || n.asText().indexOf(0)>=0 || result.contains(n.asText())) throw ApiException.invalid(key+" 条目无效或重复");
            result.add(n.asText());
        } return result;
    }
    public static String time(JsonNode b,String key) {
        String s=text(b,key,5); try { if(!s.matches("\\d{2}:\\d{2}")) throw new IllegalArgumentException(); LocalTime.parse(s); } catch(Exception e) { throw ApiException.invalid(key+" 应为HH:mm"); } return s;
    }
    public static void config(String feature,JsonNode c) {
        if(!FEATURES.containsKey(feature)) throw ApiException.invalid("不支持的策略类型");
        if(c==null || !c.isObject() || c.toString().length()>32768) throw ApiException.invalid("策略设置须为32KiB以内的对象");
        switch(feature) {
            case "desktop" -> {
                object(c,"assistantVisible","breakLock","disablePasswordUnlock","lockWallpaperId");
                bool(c,"assistantVisible");bool(c,"breakLock");bool(c,"disablePasswordUnlock");optional(c,"lockWallpaperId",128);
            }
            case "exit" -> { object(c,"requireIdentity","maxSessionMinutes"); bool(c,"requireIdentity");integer(c,"maxSessionMinutes",1,240); }
            case "popup" -> {
                object(c,"pickWindow","screenshotFilter","screenshotTemplateIds","superBlock","superBlockUntil","whiteWindows","aiRecognition","confidence");
                bool(c,"pickWindow");bool(c,"screenshotFilter");bool(c,"superBlock");bool(c,"aiRecognition");
                number(c,"superBlockUntil",0,4102444800000L);strings(c,"whiteWindows",100,128,true);integer(c,"confidence",1,100);
                strings(c,"screenshotTemplateIds",20,36,true);
                if(c.path("screenshotFilter").asBoolean() && c.path("screenshotTemplateIds").isEmpty())throw ApiException.invalid("截图过滤至少需要一份截图模板");
                if(c.path("superBlock").asBoolean() && c.path("superBlockUntil").longValue()==0) throw ApiException.invalid("超级拦截必须指定结束时间");
            }
            case "software" -> {
                object(c,"autoUpdate","maintenanceStart","maintenanceEnd","allowUninstall","requireSigned","allowedAppIds");
                bool(c,"autoUpdate");bool(c,"allowUninstall");bool(c,"requireSigned");time(c,"maintenanceStart");time(c,"maintenanceEnd");strings(c,"allowedAppIds",100,128,true);
            }
            case "risk" -> {
                object(c,"avoidLessons","sampleSeconds","verifySamples","retentionDays","categories","threshold","recipients","responses");
                bool(c,"avoidLessons");integer(c,"sampleSeconds",1,600);integer(c,"verifySamples",1,10);integer(c,"retentionDays",1,365);integer(c,"threshold",1,100);
                if(!CATEGORIES.containsAll(strings(c,"categories",10,32,false))) throw ApiException.invalid("风险分类无效");
                object(c.path("recipients"),"LOW","MEDIUM","HIGH");object(c.path("responses"),"LOW","MEDIUM","HIGH");
                for(String level:List.of("LOW","MEDIUM","HIGH")) {
                    strings(c.path("recipients"),level,30,36,true);
                    if(!Set.of("NOTIFY","LOCK","TTS").containsAll(strings(c.path("responses"),level,3,10,false))) throw ApiException.invalid("风险响应无效");
                }
            }
            case "eyecare" -> {
                object(c,"everyMinutes","breakSeconds","allowPause","pauseMaxMinutes");integer(c,"everyMinutes",1,180);integer(c,"breakSeconds",10,600);bool(c,"allowPause");integer(c,"pauseMaxMinutes",1,30);
            }
            case "usb" -> { object(c,"disconnectReminder","quietInLessons","hardwareModels");bool(c,"disconnectReminder");bool(c,"quietInLessons");strings(c,"hardwareModels",100,128,false); }
            case "network" -> {
                object(c,"host","port","protocol","durationSeconds","maxMbps");
                String host=text(c,"host",253);
                if(!host.matches("[A-Za-z0-9][A-Za-z0-9.:-]{0,252}") || host.contains("..")) throw ApiException.invalid("探测目标只允许IP或主机名");
                integer(c,"port",1,65535);choice(c,"protocol",Set.of("TCP","UDP","TLS","RTSP"));integer(c,"durationSeconds",1,30);integer(c,"maxMbps",1,1000);
            }
        }
    }
    public static long command(String type,JsonNode p) {
        switch(type) {
            case "FEATURE_POLICY_APPLY" -> {
                object(p,"policyId","revision","feature","config","enabled");OpsSupport.requestId(text(p,"policyId",36));number(p,"revision",1,Long.MAX_VALUE);bool(p,"enabled");config(text(p,"feature",24),p.path("config"));
            }
            case "SOFTWARE_INVENTORY","POPUP_PICK_WINDOW" -> object(p);
            case "SOFTWARE_UNINSTALL" -> { object(p,"appId");text(p,"appId",128); }
            case "SOFTWARE_DISABLE" -> { object(p,"appId","disabled");text(p,"appId",128);bool(p,"disabled"); }
            case "OS_ACTIVATE" -> { object(p,"activationRef");OpsSupport.requestId(text(p,"activationRef",36)); }
            case "NETWORK_PROBE" -> config("network",p);
            default -> throw ApiException.invalid("不支持的扩展操作");
        }
        return type.equals("SOFTWARE_UNINSTALL")?600000:120000;
    }
    public static String capability(String action,String feature) {
        return switch(action) {
            case "FEATURE_POLICY_APPLY" -> "extensions.policy."+feature+".v1";
            case "SOFTWARE_INVENTORY" -> "extensions.software.inventory.v1";
            case "SOFTWARE_UNINSTALL" -> "extensions.software.uninstall.v1";
            case "SOFTWARE_DISABLE" -> "extensions.software.disable.v1";
            case "OS_ACTIVATE" -> "extensions.os.activate.v1";
            case "NETWORK_PROBE" -> "extensions.network.probe.v1";
            case "POPUP_PICK_WINDOW" -> "extensions.popup.pick.v1";
            default -> throw ApiException.invalid("不支持的扩展操作");
        };
    }
}
