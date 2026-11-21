package io.github.classaegis.server.dashboard;

import io.github.classaegis.server.auth.SchoolContext;
import io.github.classaegis.server.common.Db;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.*;

@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {
    private final Db db; private final SchoolContext school;
    public DashboardController(Db db, SchoolContext school) { this.db=db; this.school=school; }
    @GetMapping("/summary") public Object summary() {
        String id=school.id(); long now=Db.now();
        Map<String,Object> devices=new LinkedHashMap<>();
        devices.put("total",db.count("SELECT COUNT(*) FROM device WHERE school_id=?",id));
        devices.put("online",db.count("SELECT COUNT(*) FROM device WHERE school_id=? AND online=TRUE",id));
        devices.put("offline",db.count("SELECT COUNT(*) FROM device WHERE school_id=? AND online=FALSE",id));
        devices.put("stale",db.count("SELECT COUNT(*) FROM device WHERE school_id=? AND online=TRUE AND last_seen_at<?",id,now-180000));
        Map<String,Object> commands=new LinkedHashMap<>();
        for(String state:List.of("PENDING","DELIVERED","EXECUTING","SUCCESS","FAILED","EXPIRED")) commands.put(state,db.count("SELECT COUNT(*) FROM command_target t JOIN command_task k ON k.id=t.task_id WHERE k.school_id=? AND t.status=?",id,state));
        Map<String,Object> queue=new LinkedHashMap<>();
        queue.put("undelivered",db.count("SELECT COUNT(*) FROM command_delivery d JOIN command_target t ON t.id=d.target_id JOIN command_task k ON k.id=t.task_id WHERE k.school_id=? AND t.dispatch_allowed=TRUE AND t.status IN ('PENDING','DELIVERED')",id));
        queue.put("cloudOutbox",db.count("SELECT COUNT(*) FROM cloud_outbox WHERE state IN ('READY','SENDING')"));
        queue.put("cloudIsolated",db.count("SELECT COUNT(*) FROM cloud_outbox WHERE state='ISOLATED'"));
        return Map.of("generatedAt",now,"devices",devices,"commands",commands,"queue",queue);
    }
}
