package io.github.classaegis.server.audit;

import io.github.classaegis.server.auth.SchoolContext;
import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.cloud.CloudOutbox;
import io.github.classaegis.server.common.Db;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

@Service
public class AuditService {
    private final Db db; private final SchoolContext school; private final CloudOutbox outbox;
    public AuditService(Db db, SchoolContext school, CloudOutbox outbox) { this.db = db; this.school = school; this.outbox = outbox; }
    @Transactional
    public void record(String actor, String action, String resource, String outcome) {
        String id = Db.id(), requestId = Db.id(); long now = Db.now();
        var context=org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if(context instanceof org.springframework.web.context.request.ServletRequestAttributes servlet) {
            Object correlation=servlet.getRequest().getAttribute("sp.requestId");
            if(correlation instanceof String value) requestId=value;
        }
        db.update("INSERT INTO audit_log(id,school_id,actor,action,resource,outcome,request_id,created_at) VALUES(?,?,?,?,?,?,?,?)", id, school.id(), actor, action, resource, outcome, requestId, now);
        outbox.enqueue("audit-events:batch", List.of(Map.of("eventId", id, "actor", Secrets.hash(actor), "action", action, "resource", resource, "outcome", outcome, "requestId", requestId, "ts", now)));
    }
    public List<Map<String,Object>> list(long before, int limit) {
        return db.list("SELECT * FROM audit_log WHERE school_id=? AND created_at<? ORDER BY created_at DESC,id DESC LIMIT ?", school.id(), before, Math.max(1, Math.min(100,limit)));
    }
}
