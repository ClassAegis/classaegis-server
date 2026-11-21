package io.github.classaegis.server.operations;

import io.github.classaegis.server.common.Db;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Component
@ConditionalOnProperty(name="sp.operations.jobs-enabled",havingValue="true",matchIfMissing=true)
public class OperationsJobs {
    private final OpsSupport o;private final ScheduleService schedules;private final HealthService health;private final StorageService storage;
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(OperationsJobs.class);
    public OperationsJobs(OpsSupport o,ScheduleService schedules,HealthService health,StorageService storage){this.o=o;this.schedules=schedules;this.health=health;this.storage=storage;}
    @Scheduled(initialDelay=20000,fixedDelay=10000) public void schedules(){for(var row:o.db.list("SELECT id FROM control_schedule WHERE school_id=? AND enabled=TRUE AND next_run_at<=? ORDER BY next_run_at LIMIT 50",o.school.id(),Db.now()))try{schedules.runDue(Db.str(row,"id"));}catch(Exception e){log.warn("Schedule {} postponed: {}",Db.str(row,"id"),e.getClass().getSimpleName());}}
    @Scheduled(initialDelay=30000,fixedDelay=60000) public void health(){health.scan("health-scanner");}
    @Scheduled(initialDelay=25000,fixedDelay=10000,scheduler="backupScheduler") public void backups(){storage.scheduled();storage.work();}
    @Scheduled(initialDelay=120000,fixedDelay=3600000,scheduler="backupScheduler") public void retention(){storage.retain();}
}
