package io.github.classaegis.server.operations;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.common.ApiException;
import io.github.classaegis.server.common.Db;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class AssetLifecycleService {
    private static final String PROFILE = """
        SELECT d.id,d.name,d.sn,a.asset_code,p.name AS room_name,
               DATE_FORMAT(a.purchased_at,'%Y-%m-%d') AS purchased_at,
               DATE_FORMAT(a.warranty_until,'%Y-%m-%d') AS warranty_until,
               a.supplier,a.purchase_cost AS cost,
               COALESCE(a.lifecycle_state,'IN_USE') AS state,
               COALESCE(a.lifecycle_revision,0) AS revision
        """;
    private static final String DEVICES = """
        FROM device d LEFT JOIN device_asset a ON a.device_id=d.id
        LEFT JOIN campus_place p ON p.id=a.place_id WHERE d.school_id=?
        """;
    private static final String ORDERS = "FROM work_order WHERE school_id=? AND device_id=?";
    private static final BigDecimal MAX_COST = new BigDecimal("9999999999.99");
    private final OpsSupport ops;
    private final AuditService audit;

    public AssetLifecycleService(OpsSupport ops, AuditService audit) {
        this.ops = ops;
        this.audit = audit;
    }

    public Map<String,Object> list(String query, int offset, int limit) {
        OpsSupport.page(offset,limit);
        if (query.length()>128) throw ApiException.invalid("搜索内容过长");
        String filter = " AND (?='' OR LOCATE(?,CONCAT_WS(' ',d.name,d.sn,a.asset_code))>0)";
        String term = query.strip(), school = ops.school.id();
        var items = ops.db.list(PROFILE + DEVICES + filter + " ORDER BY d.sn,d.id LIMIT ? OFFSET ?",school,term,term,limit,offset);
        return Map.of("items",items,"total",ops.db.count("SELECT COUNT(*) " + DEVICES + filter,school,term,term));
    }

    @Transactional(readOnly = true)
    public Map<String,Object> detail(String id,int eventOffset,int orderOffset,int limit) {
        OpsSupport.page(eventOffset,limit);
        OpsSupport.page(orderOffset,limit);
        var profile = profile(id);
        var events = ops.db.list("""
            SELECT e.revision,e.event_type AS type,e.state_after,e.note,e.created_at AS at,u.display_name AS actor
            FROM device_asset_event e JOIN sys_user u ON u.id=e.actor_id
            WHERE e.device_id=? ORDER BY e.revision DESC LIMIT ? OFFSET ?
            """,id,limit,eventOffset);
        var orders = ops.db.list("SELECT id,title,state,updated_at " + ORDERS + " ORDER BY updated_at DESC,id DESC LIMIT ? OFFSET ?",
            ops.school.id(),id,limit,orderOffset);
        return Map.of("profile",profile,"history",events,"workOrders",orders,
            "eventTotal",ops.db.count("SELECT COUNT(*) FROM device_asset_event WHERE device_id=?",id),
            "orderTotal",ops.db.count("SELECT COUNT(*) " + ORDERS,ops.school.id(),id));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String,Object> save(String id, JsonNode body, String actor) {
        LocalDate purchased = date(OpsSupport.text(body,"purchasedAt",10));
        String until = OpsSupport.text(body,"warrantyUntil",10,true);
        LocalDate warranty = until.isEmpty()?null:date(until);
        if (warranty!=null && warranty.isBefore(purchased)) throw ApiException.invalid("保修截止日期不能早于采购日期");
        String supplier = OpsSupport.text(body,"supplier",80,true);
        JsonNode amount = body.path("cost");
        if (!amount.isNumber()) throw ApiException.invalid("采购金额无效");
        BigDecimal cost = amount.decimalValue();
        if (cost.signum()<0 || cost.compareTo(MAX_COST)>0 || cost.stripTrailingZeros().scale()>2)
            throw ApiException.invalid("采购金额超出范围或超过两位小数");
        var before = lockProfile(id,actor);
        OpsSupport.revision(before,body);
        ensureAsset(id);
        ops.db.update("""
            UPDATE device_asset SET purchased_at=?,warranty_until=?,supplier=?,purchase_cost=?,
                lifecycle_revision=lifecycle_revision+1 WHERE device_id=?
            """,purchased,warranty,supplier,cost,id);
        audit.record(actor,"ASSET_LIFECYCLE_PROFILE",id,"SUCCESS");
        return profile(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String,Object> record(String id,JsonNode body,String actor) {
        String request = OpsSupport.requestId(OpsSupport.text(body,"requestId",36));
        String type = OpsSupport.text(body,"type",8), note = OpsSupport.text(body,"note",500);
        var before = lockProfile(id,actor);
        var existing = ops.db.one("SELECT revision,actor_id,event_type,note,state_after,created_at FROM device_asset_event WHERE device_id=? AND request_id=?",id,request);
        if (existing!=null) {
            if (!actor.equals(existing.get("actor_id")) || !type.equals(existing.get("event_type")) || !note.equals(existing.get("note"))
                || !body.path("revision").isIntegralNumber() || body.path("revision").longValue()!=Db.num(existing,"revision")-1)
                throw new ApiException(409,"E_REQUEST_CONFLICT","登记标识已用于其他资产事项");
            return existing;
        }
        OpsSupport.revision(before,body);
        String state = Db.str(before,"state");
        String next = switch (type) {
            case "REPAIR" -> state.equals("IN_USE")?"REPAIR":null;
            case "RETURN" -> state.equals("REPAIR")?"IN_USE":null;
            case "PART" -> state.equals("RETIRED")?null:state;
            case "RETIRE" -> state.equals("RETIRED")?null:"RETIRED";
            default -> throw ApiException.invalid("资产事项类型无效");
        };
        if (next==null) throw new ApiException(409,"E_ASSET_LIFECYCLE_STATE","当前资产状态不允许登记该事项");
        ensureAsset(id);
        long revision = Db.num(before,"revision")+1, now = Db.now();
        ops.db.update("UPDATE device_asset SET lifecycle_state=?,lifecycle_revision=? WHERE device_id=?",next,revision,id);
        ops.db.update("""
            INSERT INTO device_asset_event(device_id,revision,request_id,event_type,state_after,note,actor_id,created_at)
            VALUES(?,?,?,?,?,?,?,?)
            """,id,revision,request,type,next,note,actor,now);
        audit.record(actor,"ASSET_LIFECYCLE_EVENT",id,type);
        return ops.db.one("SELECT revision,actor_id,event_type,note,state_after,created_at FROM device_asset_event WHERE device_id=? AND revision=?",id,revision);
    }

    private Map<String,Object> lockProfile(String id,String actor) {
        if (!Set.of("ADMIN","OPERATOR").contains(ops.activeRole(actor))) throw ApiException.denied();
        if (ops.db.one("SELECT id FROM device WHERE school_id=? AND id=? FOR UPDATE",ops.school.id(),id)==null) throw missing();
        return profile(id);
    }

    private Map<String,Object> profile(String id) {
        var row = ops.db.one(PROFILE + DEVICES + " AND d.id=?",ops.school.id(),id);
        if (row==null) throw missing();
        return row;
    }

    private void ensureAsset(String id) {
        // 同一设备行锁也用于普通资产登记，避免两种入口同时创建基础资料。
        if (ops.db.count("SELECT COUNT(*) FROM device_asset WHERE device_id=?",id)==0)
            ops.db.update("INSERT INTO device_asset(device_id,school_id,revision,updated_at) VALUES(?,?,0,?)",id,ops.school.id(),Db.now());
    }

    private static LocalDate date(String value) {
        try {
            var date = LocalDate.parse(value);
            if (date.getYear()>=1000 && date.getYear()<=9999) return date;
        } catch (DateTimeParseException ignored) { }
        throw ApiException.invalid("采购或保修日期无效");
    }

    private static ApiException missing() {
        return new ApiException(404,"E_DEVICE_NOT_FOUND","设备不存在");
    }
}
