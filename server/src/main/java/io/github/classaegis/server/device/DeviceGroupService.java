package io.github.classaegis.server.device;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.auth.SchoolContext;
import io.github.classaegis.server.common.ApiException;
import io.github.classaegis.server.common.Db;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class DeviceGroupService {
    private final Db db; private final SchoolContext school; private final AuditService audit;
    public DeviceGroupService(Db db, SchoolContext school, AuditService audit) { this.db=db; this.school=school; this.audit=audit; }

    public List<Map<String,Object>> list() {
        return db.list("SELECT g.id,g.name,g.parent_id,g.sort,COUNT(d.id) AS device_count FROM device_group g LEFT JOIN device d ON d.group_id=g.id AND d.school_id=g.school_id WHERE g.school_id=? GROUP BY g.id,g.name,g.parent_id,g.sort ORDER BY g.sort,g.name,g.id", school.id());
    }

    @Transactional public Map<String,Object> create(String name, String parentId, int sort, String actor) {
        String clean=cleanName(name); validateParent(parentId);
        if(parentId!=null && db.count("SELECT COUNT(*) FROM device_group WHERE id=? AND school_id=?",parentId,school.id())==0) throw new ApiException(404,"E_GROUP_NOT_FOUND","parent group not found");
        String id=Db.id();
        db.update("INSERT INTO device_group(id,school_id,name,parent_id,sort) VALUES(?,?,?,?,?)",id,school.id(),clean,parentId,sort);
        audit.record(actor,"DEVICE_GROUP_CREATE",id,"SUCCESS");
        Map<String,Object> result=new LinkedHashMap<>(); result.put("id",id); result.put("name",clean); result.put("parentId",parentId); result.put("sort",sort); result.put("deviceCount",0); return result;
    }

    @Transactional public Map<String,Object> rename(String id, String name, String parentId, Integer sort, String actor) {
        var row=group(id); String clean=name==null?Db.str(row,"name"):cleanName(name);
        if(parentId!=null) {
            validateParent(parentId);
            if(id.equals(parentId)) throw ApiException.invalid("group cannot be its own parent");
            if(db.count("SELECT COUNT(*) FROM device_group WHERE id=? AND school_id=?",parentId,school.id())==0) throw new ApiException(404,"E_GROUP_NOT_FOUND","parent group not found");
            ensureNoCycle(id,parentId);
        }
        String actualParent=parentId==null?Db.str(row,"parent_id"):parentId;
        int actualSort=sort==null?(int)Db.num(row,"sort"):sort;
        db.update("UPDATE device_group SET name=?,parent_id=?,sort=? WHERE id=? AND school_id=?",clean,actualParent.isBlank()?null:actualParent,actualSort,id,school.id());
        audit.record(actor,"DEVICE_GROUP_UPDATE",id,"SUCCESS");
        Map<String,Object> result=new LinkedHashMap<>(); result.put("id",id); result.put("name",clean); result.put("parentId",actualParent.isBlank()?null:actualParent); result.put("sort",actualSort); return result;
    }

    @Transactional public void delete(String id, String actor) {
        group(id);
        if(db.count("SELECT COUNT(*) FROM device WHERE group_id=? AND school_id=?",id,school.id())>0) throw new ApiException(409,"E_GROUP_NOT_EMPTY","unassign devices before deleting group");
        if(db.count("SELECT COUNT(*) FROM device_group WHERE parent_id=? AND school_id=?",id,school.id())>0) throw new ApiException(409,"E_GROUP_NOT_EMPTY","delete child groups first");
        db.update("DELETE FROM device_group WHERE id=? AND school_id=?",id,school.id());
        audit.record(actor,"DEVICE_GROUP_DELETE",id,"SUCCESS");
    }

    @Transactional public Map<String,Object> assign(String deviceId, String groupId, String actor) {
        if(db.count("SELECT COUNT(*) FROM device WHERE id=? AND school_id=?",deviceId,school.id())==0) throw new ApiException(404,"E_DEVICE_NOT_FOUND","device not found");
        if(groupId!=null && !groupId.isBlank() && db.count("SELECT COUNT(*) FROM device_group WHERE id=? AND school_id=?",groupId,school.id())==0) throw new ApiException(404,"E_GROUP_NOT_FOUND","group not found");
        String actual=groupId==null||groupId.isBlank()?null:groupId;
        db.update("UPDATE device SET group_id=? WHERE id=? AND school_id=?",actual,deviceId,school.id());
        audit.record(actor,"DEVICE_GROUP_ASSIGN",deviceId,"SUCCESS");
        Map<String,Object> result=new LinkedHashMap<>(); result.put("deviceId",deviceId); result.put("groupId",actual); return result;
    }

    private Map<String,Object> group(String id) {
        var row=db.one("SELECT * FROM device_group WHERE id=? AND school_id=?",id,school.id());
        if(row==null) throw new ApiException(404,"E_GROUP_NOT_FOUND","group not found");
        return row;
    }
    private static String cleanName(String value) {
        if(value==null || value.isBlank() || value.trim().length()>128) throw ApiException.invalid("group name must be 1..128 characters");
        return value.trim();
    }
    private static void validateParent(String parentId) { if(parentId!=null && (parentId.isBlank() || parentId.length()>36)) throw ApiException.invalid("invalid parentId"); }
    private void ensureNoCycle(String id, String parentId) {
        String current=parentId;
        for(int depth=0;depth<100 && current!=null && !current.isBlank();depth++) {
            if(id.equals(current)) throw ApiException.invalid("group hierarchy contains a cycle");
            var row=db.one("SELECT parent_id FROM device_group WHERE id=? AND school_id=?",current,school.id());
            current=row==null?null:Db.str(row,"parent_id");
        }
        if(current!=null && !current.isBlank()) throw ApiException.invalid("group hierarchy is too deep");
    }
}
