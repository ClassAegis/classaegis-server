package io.github.classaegis.server.operations;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.command.CommandProtocol;
import io.github.classaegis.server.common.ApiException;
import io.github.classaegis.server.common.Db;
import io.github.classaegis.server.extensions.FeatureAssetService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class WorkOrderService {
    private static final int PHOTO_LIMIT = 220 * 1024;
    private static final long SCHOOL_PHOTO_LIMIT = 100L * 1024 * 1024;
    private static final Map<String, Set<String>> TRANSITIONS = Map.of(
        "NEW", Set.of("ASSIGNED"), "ASSIGNED", Set.of("IN_PROGRESS"),
        "IN_PROGRESS", Set.of("RESOLVED"), "RESOLVED", Set.of("IN_PROGRESS", "CLOSED"),
        "CLOSED", Set.of());
    private static final String JOIN = """
        FROM work_order w JOIN device d ON d.id=w.device_id
        JOIN sys_user r ON r.id=w.reporter_id LEFT JOIN sys_user a ON a.id=w.assignee_id
        """;
    private static final String SUMMARY = """
        w.id,w.device_id,w.title,w.priority,w.state,w.revision,w.created_at,w.updated_at,
        d.name AS device_name,d.sn AS device_sn,r.display_name AS reporter,a.display_name AS assignee
        """;

    private final OpsSupport ops;
    private final AuditService audit;

    public WorkOrderService(OpsSupport ops, AuditService audit) {
        this.ops = ops;
        this.audit = audit;
    }

    public Object list(String query, String state, int offset, int limit, String actor) {
        boolean teacher = teacher(account(actor));
        OpsSupport.page(offset, limit);
        if (query.length() > 100 || !state.isEmpty() && !TRANSITIONS.containsKey(state))
            throw ApiException.invalid("搜索范围或状态无效");
        var school = ops.school.id();
        String scope = teacher ? " AND w.reporter_id=?" : "";
        String where = " WHERE w.school_id=?" + scope;
        var params = new ArrayList<Object>();
        params.add(school);
        if (teacher) params.add(actor);
        if (!state.isEmpty()) {
            where += " AND w.state=?";
            params.add(state);
        }
        if (!query.isBlank()) {
            where += " AND LOCATE(LOWER(?), LOWER(CONCAT_WS(' ',w.id,w.title,d.name,d.sn)))>0";
            params.add(query.strip());
        }
        long total = ops.db.count("SELECT COUNT(*) " + JOIN + where, params.toArray());
        params.add(limit);
        params.add(offset);
        var rows = ops.db.list("SELECT " + SUMMARY + JOIN + where + " ORDER BY w.updated_at DESC,w.id DESC LIMIT ? OFFSET ?", params.toArray());
        var counts = new LinkedHashMap<String, Long>();
        Object[] scopeParams = teacher ? new Object[]{school, actor} : new Object[]{school};
        for (var row : ops.db.list("SELECT w.state,COUNT(*) AS total FROM work_order w WHERE w.school_id=?" + scope + " GROUP BY w.state", scopeParams))
            counts.put(Db.str(row, "state"), Db.num(row, "total"));
        return Map.of("items", rows, "total", total, "counts", counts);
    }

    public Object assignees(String actor) {
        if (!"ADMIN".equals(Db.str(account(actor), "role"))) throw forbidden();
        return ops.db.list("SELECT id,username,display_name FROM sys_user WHERE school_id=? AND enabled=TRUE AND role IN ('ADMIN','OPERATOR') ORDER BY username LIMIT 500", ops.school.id());
    }

    public Map<String, Object> detail(String id, String actor) {
        var user = account(actor);
        var row = ops.db.one("SELECT " + SUMMARY + ",w.description,w.reporter_id,w.assignee_id " + JOIN + " WHERE w.school_id=? AND w.id=?", ops.school.id(), id);
        checkVisible(row, user);
        row.put("history", ops.db.list("""
            SELECT e.revision,e.created_at AS at,e.state,e.note AS text,u.display_name AS actor
            FROM work_order_event e JOIN sys_user u ON u.id=e.actor_id
            WHERE e.ticket_id=? ORDER BY e.revision
            """, id));
        row.put("photos", ops.db.list("SELECT id,name,mime,byte_size FROM work_order_photo WHERE ticket_id=? ORDER BY id", id));
        row.put("allowedTransitions", TRANSITIONS.get(Db.str(row, "state")).stream()
            .filter(next -> canTransition(row, user, next)).sorted().toList());
        return row;
    }

    public Map<String, Object> photo(String id, String photoId, String actor) {
        var user = account(actor);
        var row = ops.db.one("""
            SELECT p.mime,p.content_base64,w.reporter_id
            FROM work_order_photo p JOIN work_order w ON w.id=p.ticket_id
            WHERE w.school_id=? AND w.id=? AND p.id=?
            """, ops.school.id(), id, photoId);
        checkVisible(row, user);
        return Map.of("mime", Db.str(row, "mime"), "base64", Db.str(row, "content_base64"));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> create(JsonNode body, String actor) {
        var user = account(actor);
        if (!Set.of("ADMIN", "OPERATOR", "TEACHER").contains(Db.str(user, "role"))) throw forbidden();
        String deviceId = OpsSupport.text(body, "deviceId", 36);
        String requestId = OpsSupport.requestId(OpsSupport.text(body, "requestId", 36));
        String title = OpsSupport.text(body, "title", 100);
        String description = OpsSupport.text(body, "description", 1500);
        String priority = OpsSupport.text(body, "priority", 6);
        if (!Set.of("NORMAL", "HIGH").contains(priority)) throw ApiException.invalid("优先级无效");
        var images = body.path("photos");
        if (!images.isArray() || images.size() > 3) throw ApiException.invalid("最多添加三张照片");
        var hash = Secrets.hash(CommandProtocol.canonicalPayload(ops.json.write(body)));
        var school = ops.school.id();
        ops.lockSchool();
        var existing = ops.db.one("SELECT id,request_hash FROM work_order WHERE school_id=? AND reporter_id=? AND request_id=? FOR UPDATE", school, actor, requestId);
        if (existing != null) {
            if (!hash.equals(Db.str(existing, "request_hash"))) throw new ApiException(409, "E_REQUEST_CONFLICT", "提交标识已用于不同内容");
            return detail(Db.str(existing, "id"), actor);
        }
        if (ops.db.count("SELECT COUNT(*) FROM device WHERE school_id=? AND id=?", school, deviceId) != 1) throw missing();
        var photos = new ArrayList<Photo>();
        for (var image : images) photos.add(readPhoto(image));
        if (!photos.isEmpty()) {
            long used = ops.db.count("SELECT COALESCE(SUM(p.byte_size),0) FROM work_order_photo p JOIN work_order w ON w.id=p.ticket_id WHERE w.school_id=?", school);
            if (used + photos.stream().mapToLong(Photo::size).sum() > SCHOOL_PHOTO_LIMIT)
                throw new ApiException(409, "E_PHOTO_QUOTA", "校内工单照片已达到容量上限");
        }
        String id = Db.id();
        long now = Db.now();
        ops.db.update("""
            INSERT INTO work_order (id,school_id,device_id,reporter_id,request_id,request_hash,title,description,priority,state,created_at,updated_at)
            VALUES (?,?,?,?,?,?,?,?,?,'NEW',?,?)
            """, id, school, deviceId, actor, requestId, hash, title, description, priority, now, now);
        ops.db.update("INSERT INTO work_order_event (ticket_id,revision,actor_id,state,note,created_at) VALUES (?,0,?,'NEW',?,?)",
            id, actor, "提交报修", now);
        for (var photo : photos)
            ops.db.update("INSERT INTO work_order_photo (id,ticket_id,name,mime,content_base64,byte_size) VALUES (?,?,?,?,?,?)",
                Db.id(), id, photo.name(), photo.mime(), photo.base64(), photo.size());
        audit.record(actor, "WORK_ORDER_CREATE", id, "SUCCESS");
        return detail(id, actor);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> move(String id, JsonNode body, String actor) {
        var user = account(actor);
        String next = OpsSupport.text(body, "state", 12);
        String note = OpsSupport.text(body, "note", 500);
        var school = ops.school.id();
        var row = ops.db.one("SELECT * FROM work_order WHERE school_id=? AND id=? FOR UPDATE", school, id);
        checkVisible(row, user);
        OpsSupport.revision(row, body);
        if (!TRANSITIONS.get(Db.str(row, "state")).contains(next)) throw new ApiException(409, "E_WORK_ORDER_STATE", "当前状态不能执行该操作");
        if (!canTransition(row, user, next)) throw forbidden();
        Object assignee = row.get("assignee_id");
        if ("ASSIGNED".equals(next)) {
            assignee = OpsSupport.text(body, "assigneeId", 36);
            if (ops.db.count("SELECT COUNT(*) FROM sys_user WHERE id=? AND school_id=? AND enabled=TRUE AND role IN ('ADMIN','OPERATOR')", assignee, school) != 1)
                throw ApiException.invalid("请选择有效的处理账号");
        }
        long revision = Db.num(row, "revision") + 1;
        long now = Db.now();
        ops.db.update("UPDATE work_order SET state=?,assignee_id=?,revision=?,updated_at=? WHERE school_id=? AND id=?",
            next, assignee, revision, now, school, id);
        ops.db.update("INSERT INTO work_order_event (ticket_id,revision,actor_id,state,note,created_at) VALUES (?,?,?,?,?,?)",
            id, revision, actor, next, note, now);
        audit.record(actor, "WORK_ORDER_TRANSITION", id, next);
        return detail(id, actor);
    }

    private static boolean canTransition(Map<String, Object> row, Map<String, Object> user, String next) {
        String role = Db.str(user, "role");
        if ("ADMIN".equals(role)) return true;
        String actor = Db.str(user, "id");
        if (teacher(user)) return "RESOLVED".equals(Db.str(row, "state")) && actor.equals(row.get("reporter_id"));
        if (!"OPERATOR".equals(role)) return false;
        if ("RESOLVED".equals(Db.str(row, "state"))) {
            return actor.equals(row.get("reporter_id")) || "IN_PROGRESS".equals(next) && actor.equals(row.get("assignee_id"));
        }
        return !"ASSIGNED".equals(next) && actor.equals(row.get("assignee_id"));
    }

    public Map<String, Object> repairDevice(String id, String actor) {
        if (!teacher(account(actor))) throw forbidden();
        var device = ops.db.one("SELECT id,name,sn FROM device WHERE school_id=? AND id=?", ops.school.id(), id);
        if (device == null) throw missing();
        return device;
    }

    private static boolean teacher(Map<String, Object> user) {
        return "TEACHER".equals(Db.str(user, "role"));
    }

    private static void checkVisible(Map<String, Object> row, Map<String, Object> user) {
        if (row == null || teacher(user) && !Db.str(user, "id").equals(row.get("reporter_id"))) throw missing();
    }

    private Map<String, Object> account(String id) {
        var row = ops.db.one("SELECT id,role FROM sys_user WHERE school_id=? AND id=? AND enabled=TRUE", ops.school.id(), id);
        if (row == null) throw forbidden();
        return row;
    }

    private static Photo readPhoto(JsonNode image) {
        String name = OpsSupport.text(image, "name", 100);
        String mime = OpsSupport.text(image, "mime", 10);
        String base64 = OpsSupport.text(image, "base64", (PHOTO_LIMIT + 2) / 3 * 4);
        if (!Set.of("image/jpeg", "image/png").contains(mime)) throw ApiException.invalid("仅支持 PNG/JPEG 照片");
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(base64); }
        catch (IllegalArgumentException e) { throw ApiException.invalid("照片编码无效"); }
        if (bytes.length > PHOTO_LIMIT) throw ApiException.invalid("单张照片不得超过 220 KiB");
        FeatureAssetService.validateImage(bytes, mime);
        return new Photo(name, mime, base64, bytes.length);
    }

    private record Photo(String name, String mime, String base64, int size) {}
    private static ApiException forbidden() { return new ApiException(403, "E_SCOPE_DENIED", "当前账号无权执行该操作"); }
    private static ApiException missing() { return new ApiException(404, "E_NOT_FOUND", "设备、工单或附件不存在"); }
}
