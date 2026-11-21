package io.github.classaegis.server.cloud;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.common.Db;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/cloud")
public class CloudController {
    private final CloudCoordinator cloud; private final Db db; private final AuditService audit; private final CloudNotifications notifications;
    public CloudController(CloudCoordinator cloud,Db db,AuditService audit,CloudNotifications notifications) { this.cloud=cloud; this.db=db; this.audit=audit; this.notifications=notifications; }
    @GetMapping("/status") public Object status() { var result=cloud.status(); result.put("notifications",notifications.status()); return result; }
    @GetMapping("/isolated") public Object isolated() {
        return Map.of("outbox",db.list("SELECT id,request_id,kind,attempts,last_error,created_at FROM cloud_outbox WHERE state='ISOLATED' ORDER BY id LIMIT 100"),"inbox",db.list("SELECT command_id,seq,reason,attempts,created_at FROM cloud_inbox WHERE state='ISOLATED' ORDER BY seq LIMIT 100"));
    }
    @PostMapping("/retry-control") @Transactional public Object control(Authentication auth) {
        db.update("UPDATE cloud_binding SET connection_state=IF(sp_id IS NULL,'UNREGISTERED','OFFLINE'),next_control_at=0,control_attempts=0 WHERE id=1");
        audit.record(auth.getName(),"CLOUD_CONTROL_RETRY","cloud","SUCCESS"); return Map.of("accepted",true);
    }
    @PostMapping("/outbox/{id}/retry") @Transactional public Object retry(@PathVariable long id,Authentication auth) {
        db.update("UPDATE cloud_outbox SET state='READY',next_attempt_at=0 WHERE id=? AND state='ISOLATED'",id);
        audit.record(auth.getName(),"CLOUD_OUTBOX_RETRY",Long.toString(id),"SUCCESS"); return Map.of("accepted",true);
    }
    @PostMapping("/inbox/{id}/retry") @Transactional public Object retryInbox(@PathVariable String id,Authentication auth) {
        var row=db.one("SELECT * FROM cloud_inbox WHERE command_id=? AND state='ISOLATED' FOR UPDATE",id);
        if(row!=null) {
            db.update("UPDATE cloud_inbox SET state='RECEIVED',next_attempt_at=0 WHERE command_id=?",id);
            if(row.get("target_id")!=null) db.update("UPDATE command_target SET status='PENDING',finished_at=NULL,error=NULL WHERE id=? AND dispatch_allowed=FALSE",row.get("target_id"));
        }
        audit.record(auth.getName(),"CLOUD_INBOX_RETRY",id,"SUCCESS"); return Map.of("accepted",true);
    }
}
