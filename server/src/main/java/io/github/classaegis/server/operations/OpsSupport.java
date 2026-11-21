package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.auth.SchoolContext;
import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import java.util.*;

@Component
public class OpsSupport {
    final Db db; final SchoolContext school; final Json json;
    public OpsSupport(Db db, SchoolContext school, Json json) { this.db=db; this.school=school; this.json=json; }
    public void lockSchool() { db.one("SELECT id FROM school WHERE id=? FOR UPDATE",school.id()); }
    public String activeRole(String actor) {
        var row=db.one("SELECT role FROM sys_user WHERE school_id=? AND id=? AND enabled=TRUE",school.id(),actor);
        if(row==null) throw ApiException.denied();
        return Db.str(row,"role");
    }
    public List<Map<String,Object>> deviceSnapshot(JsonNode ids) {
        if(!ids.isArray() || ids.isEmpty() || ids.size()>100) throw ApiException.invalid("请选择 1 至 100 台设备");
        var keys=new LinkedHashSet<String>();
        for(var value:ids) if(!value.isTextual() || !keys.add(requestId(value.asText()))) throw ApiException.invalid("设备标识重复或无效");
        var args=new ArrayList<Object>();
        args.add(school.id());args.addAll(keys);
        var rows=db.list("SELECT id,name,sn,online,last_seen_at FROM device WHERE school_id=? AND id IN ("+
            String.join(",",Collections.nCopies(keys.size(),"?"))+") ORDER BY name,id",args.toArray());
        if(rows.size()!=keys.size()) throw new ApiException(404,"E_DEVICE_NOT_FOUND","选定设备不存在");
        return rows;
    }
    public Map<String,Object> row(String table,String id,boolean lock) {
        if(!Set.of("campus_place","control_schedule","timetable_plan","health_issue","local_backup").contains(table)) throw new IllegalArgumentException();
        var value=db.one("SELECT * FROM "+table+" WHERE id=? AND school_id=?"+(lock?" FOR UPDATE":""),id,school.id());
        if(value==null) throw new ApiException(404,"E_NOT_FOUND","记录不存在"); return value;
    }
    public static String text(JsonNode b,String key,int max) { return text(b,key,max,false); }
    public static String text(JsonNode b,String key,int max,boolean optional) {
        var n=b.path(key); String s=n.asText("").strip();
        if((!optional && s.isEmpty()) || (!n.isMissingNode() && !n.isTextual()) || s.length()>max || s.indexOf(0)>=0) throw ApiException.invalid(key+" 格式或长度无效");
        return s;
    }
    public static int integer(JsonNode b,String key,int min,int max) {
        var n=b.path(key); if(!n.isIntegralNumber() || !n.canConvertToInt() || n.intValue()<min || n.intValue()>max) throw ApiException.invalid(key+" 超出范围"); return n.intValue();
    }
    public static boolean bool(JsonNode b,String key) { if(!b.path(key).isBoolean()) throw ApiException.invalid(key+" 必须是布尔值"); return b.path(key).booleanValue(); }
    public static String requestId(String value) { try { return UUID.fromString(value).toString(); } catch(Exception e) { throw ApiException.invalid("requestId 必须是 UUID"); } }
    public static void revision(Map<String,Object> row,JsonNode body) {
        if(!body.path("revision").isIntegralNumber() || body.path("revision").longValue()!=Db.num(row,"revision")) throw new ApiException(409,"E_REVISION_CONFLICT","数据已修改，请刷新后再试");
    }
    public static void page(int offset,int limit) { if(offset<0 || limit<1 || limit>100) throw ApiException.invalid("分页范围无效"); }
}
