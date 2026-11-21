package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.audit.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.util.*;

@Service
public class AssetService {
    private final OpsSupport o; private final AuditService audit;
    public AssetService(OpsSupport o,AuditService audit) { this.o=o; this.audit=audit; }
    public Object places() { return o.db.list("SELECT p.*,(SELECT COUNT(*) FROM device_asset a WHERE a.place_id=p.id) AS device_count FROM campus_place p WHERE p.school_id=? ORDER BY p.kind,p.name,p.id",o.school.id()); }
    @Transactional public Object savePlace(String id,JsonNode b,String actor) {
        o.lockSchool(); var old=id==null?null:o.row("campus_place",id,true);
        if(old==null && o.db.count("SELECT COUNT(*) FROM campus_place WHERE school_id=?",o.school.id())>=2000) throw ApiException.invalid("场地数量上限2000");
        if(old!=null) OpsSupport.revision(old,b);
        String name=OpsSupport.text(b,"name",80),kind=OpsSupport.text(b,"kind",16),parent=OpsSupport.text(b,"parentId",36,true);
        if(!Set.of("BUILDING","FLOOR","ROOM").contains(kind)) throw ApiException.invalid("场地类型无效");
        if(kind.equals("BUILDING") && !parent.isEmpty() || !kind.equals("BUILDING") && parent.isEmpty()) throw ApiException.invalid("请设置正确的上级场地");
        if(!parent.isEmpty()) {
            var p=o.row("campus_place",parent,false);
            if(parent.equals(id) || !(kind.equals("FLOOR") && Db.str(p,"kind").equals("BUILDING") || kind.equals("ROOM") && Db.str(p,"kind").equals("FLOOR"))) throw ApiException.invalid("层级必须为楼栋→楼层→教室");
        }
        if(old!=null && !kind.equals(Db.str(old,"kind"))) throw ApiException.invalid("创建后不能更改场地类型");
        if(o.db.count("SELECT COUNT(*) FROM campus_place WHERE school_id=? AND name=? AND parent_id <=> ? AND id<>?",o.school.id(),name,parent.isEmpty()?null:parent,id==null?"":id)>0) throw new ApiException(409,"E_PLACE_EXISTS","同级场地名称已存在");
        String grade=OpsSupport.text(b,"gradeName",40,true),clazz=OpsSupport.text(b,"className",40,true);
        if(!kind.equals("ROOM") && (!grade.isEmpty() || !clazz.isEmpty())) throw ApiException.invalid("只有教室可关联班级");
        if(id==null) { id=Db.id(); o.db.update("INSERT INTO campus_place(id,school_id,parent_id,kind,name,grade_name,class_name) VALUES(?,?,?,?,?,?,?)",id,o.school.id(),parent.isEmpty()?null:parent,kind,name,grade,clazz); }
        else o.db.update("UPDATE campus_place SET name=?,parent_id=?,grade_name=?,class_name=?,revision=revision+1 WHERE id=?",name,parent.isEmpty()?null:parent,grade,clazz,id);
        audit.record(actor,"PLACE_SAVE",id,"SUCCESS"); return o.row("campus_place",id,false);
    }
    @Transactional public void deletePlace(String id,long revision,String actor) {
        o.lockSchool(); var row=o.row("campus_place",id,true);
        if(Db.num(row,"revision")!=revision) throw new ApiException(409,"E_REVISION_CONFLICT","场地已修改");
        if(o.db.count("SELECT COUNT(*) FROM campus_place WHERE parent_id=?",id)>0 || o.db.count("SELECT COUNT(*) FROM device_asset WHERE place_id=?",id)>0 || o.db.count("SELECT COUNT(*) FROM timetable_room WHERE place_id=?",id)>0) throw new ApiException(409,"E_PLACE_IN_USE","场地仍有关联的下级、设备或课表");
        o.db.update("DELETE FROM campus_place WHERE id=?",id); audit.record(actor,"PLACE_DELETE",id,"SUCCESS");
    }
    public Object assets(String q,String placeId,int offset,int limit) {
        return assets(q,placeId,null,offset,limit);
    }
    public Object locations(String deviceIds) {
        if(deviceIds.isBlank()) return List.of();
        var ids=Arrays.stream(deviceIds.split(",",-1)).map(OpsSupport::requestId).distinct().toList();
        if(ids.size()>100) throw ApiException.invalid("每次最多查询100台设备场地");
        var args=new ArrayList<Object>();args.add(o.school.id());args.addAll(ids);
        return o.db.list("SELECT device_id,place_id FROM device_asset WHERE school_id=? AND device_id IN ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")",args.toArray());
    }
    public Object assets(String q,String placeId,Boolean online,int offset,int limit) {
        OpsSupport.page(offset,limit); String query=q==null?"":q.strip(); if(query.length()>128) throw ApiException.invalid("搜索内容过长");
        String place=placeId==null?"":placeId;
        String from=" FROM device d LEFT JOIN device_asset a ON a.device_id=d.id LEFT JOIN campus_place r ON r.id=a.place_id LEFT JOIN campus_place f ON f.id=r.parent_id LEFT JOIN campus_place b ON b.id=f.parent_id WHERE d.school_id=? AND (?='' OR LOCATE(?,CONCAT(d.sn,' ',d.name,' ',COALESCE(a.asset_code,'')))>0) AND (?='' OR r.id=? OR f.id=? OR b.id=?)";
        if(online!=null) from+=" AND d.online=?";
        var base=new ArrayList<Object>(List.of(o.school.id(),query,query,place,place,place,place));if(online!=null)base.add(online);
        Object[] args=base.toArray();
        var params=new ArrayList<>(Arrays.asList(args)); params.add(limit); params.add(offset);
        var rows=o.db.list("SELECT d.id,d.sn,d.name,d.online,d.last_seen_at,a.place_id,a.asset_code,a.notes,COALESCE(a.revision,0) AS revision,r.name AS room_name,f.name AS floor_name,b.name AS building_name,r.grade_name,r.class_name"+from+" ORDER BY d.sn,d.id LIMIT ? OFFSET ?",params.toArray());
        return Map.of("items",rows,"total",o.db.count("SELECT COUNT(*)"+from,args),"offset",offset,"limit",limit);
    }
    @Transactional public Object saveAsset(String deviceId,JsonNode b,String actor) {
        o.lockSchool(); save(deviceId,b); audit.record(actor,"ASSET_SAVE",deviceId,"SUCCESS"); return Map.of("saved",true);
    }
    private void save(String deviceId,JsonNode b) {
        if(o.db.one("SELECT id FROM device WHERE id=? AND school_id=? FOR UPDATE",deviceId,o.school.id())==null) throw new ApiException(404,"E_DEVICE_NOT_FOUND","设备不存在");
        var old=o.db.one("SELECT * FROM device_asset WHERE device_id=? FOR UPDATE",deviceId);
        long rev=old==null?0:Db.num(old,"revision");
        if(!b.path("revision").isIntegralNumber() || b.path("revision").longValue()!=rev) throw new ApiException(409,"E_REVISION_CONFLICT","资产信息已修改");
        String place=OpsSupport.text(b,"placeId",36,true),code=OpsSupport.text(b,"assetCode",80,true),notes=OpsSupport.text(b,"notes",500,true);
        if(!place.isEmpty() && !Db.str(o.row("campus_place",place,false),"kind").equals("ROOM")) throw ApiException.invalid("设备须关联教室");
        if(!code.isEmpty() && o.db.count("SELECT COUNT(*) FROM device_asset WHERE school_id=? AND asset_code=? AND device_id<>?",o.school.id(),code,deviceId)>0) throw new ApiException(409,"E_ASSET_CODE_EXISTS","资产编号重复");
        if(old==null) o.db.update("INSERT INTO device_asset(device_id,school_id,place_id,asset_code,notes,updated_at) VALUES(?,?,?,?,?,?)",deviceId,o.school.id(),place.isEmpty()?null:place,code.isEmpty()?null:code,notes,Db.now());
        else o.db.update("UPDATE device_asset SET place_id=?,asset_code=?,notes=?,revision=revision+1,updated_at=? WHERE device_id=?",place.isEmpty()?null:place,code.isEmpty()?null:code,notes,Db.now(),deviceId);
    }
    @Transactional public Object importAssets(JsonNode body,String actor) {
        o.lockSchool(); var rows=body.path("rows"); if(!rows.isArray() || rows.isEmpty() || rows.size()>100) throw ApiException.invalid("每批导入1—100条");
        Set<String> seen=new HashSet<>();
        for(var row:rows) {
            String sn=OpsSupport.text(row,"sn",128);
            var device=o.db.one("SELECT id FROM device WHERE school_id=? AND sn=?",o.school.id(),sn);
            if(device==null || !seen.add(sn)) throw ApiException.invalid("SN不存在或在批次中重复："+sn);
            save(Db.str(device,"id"),row);
        }
        audit.record(actor,"ASSET_IMPORT",o.school.id(),"SUCCESS"); return Map.of("accepted",rows.size());
    }
}
