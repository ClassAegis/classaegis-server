package io.github.classaegis.server.command;

import io.github.classaegis.server.common.Db;
import io.github.classaegis.server.device.DeviceService;
import io.github.classaegis.server.mqtt.MqttGateway;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class CampusJobs {
    private final Db db; private final DeviceService devices; private final CommandService commands;
    public CampusJobs(Db db,DeviceService devices,CommandService commands) { this.db=db; this.devices=devices; this.commands=commands; }
    @Scheduled(initialDelay=15000,fixedDelay=10000) public void maintenance() {
        for(var row:db.list("SELECT sn FROM device WHERE online=TRUE AND last_seen_at<? LIMIT 100",Db.now()-180000)) devices.offline(Db.str(row,"sn"),false);
        for(var row:db.list("SELECT c.id FROM command_target c JOIN command_task t ON t.id=c.task_id WHERE c.dispatch_allowed=TRUE AND c.status IN ('PENDING','DELIVERED','EXECUTING') AND ((c.executing_at IS NULL AND t.expires_at<=?) OR (c.executing_at IS NOT NULL AND c.executing_at+t.execution_timeout_ms<=?)) LIMIT 100",Db.now(),Db.now())) commands.expire(Db.str(row,"id"));
    }
}
