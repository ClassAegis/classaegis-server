-- 校内运维：场地、周期指令、多作息课表、异常和加密备份队列。
CREATE TABLE campus_place (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, parent_id VARCHAR(36),
 kind VARCHAR(16) NOT NULL, name VARCHAR(80) NOT NULL, grade_name VARCHAR(40) NOT NULL DEFAULT '',
 class_name VARCHAR(40) NOT NULL DEFAULT '', revision BIGINT NOT NULL DEFAULT 1,
 FOREIGN KEY(school_id) REFERENCES school(id), FOREIGN KEY(parent_id) REFERENCES campus_place(id),
 CHECK(kind IN ('BUILDING','FLOOR','ROOM')), INDEX ix_place_school(school_id,parent_id)
);
CREATE TABLE device_asset (
 device_id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, place_id VARCHAR(36),
 asset_code VARCHAR(80), notes VARCHAR(500) NOT NULL DEFAULT '', revision BIGINT NOT NULL DEFAULT 1,
 updated_at BIGINT NOT NULL, UNIQUE(school_id,asset_code),
 FOREIGN KEY(device_id) REFERENCES device(id), FOREIGN KEY(place_id) REFERENCES campus_place(id)
);
CREATE TABLE control_schedule (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, name VARCHAR(80) NOT NULL,
 definition MEDIUMTEXT NOT NULL, enabled BOOLEAN NOT NULL DEFAULT FALSE, revision BIGINT NOT NULL DEFAULT 1,
 next_run_at BIGINT, created_by VARCHAR(128) NOT NULL, updated_at BIGINT NOT NULL,
 FOREIGN KEY(school_id) REFERENCES school(id), INDEX ix_schedule_due(enabled,next_run_at)
);
CREATE TABLE control_schedule_run (
 id VARCHAR(36) PRIMARY KEY, schedule_id VARCHAR(36) NOT NULL, occurrence_key VARCHAR(80) NOT NULL,
 scheduled_at BIGINT NOT NULL, started_at BIGINT NOT NULL, source VARCHAR(16) NOT NULL,
 state VARCHAR(16) NOT NULL, task_id VARCHAR(36), error_code VARCHAR(64), snapshot MEDIUMTEXT NOT NULL,
 UNIQUE(schedule_id,occurrence_key), FOREIGN KEY(schedule_id) REFERENCES control_schedule(id),
 FOREIGN KEY(task_id) REFERENCES command_task(id), INDEX ix_run_schedule(schedule_id,started_at)
);
CREATE TABLE timetable_plan (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, name VARCHAR(80) NOT NULL,
 start_date DATE NOT NULL, end_date DATE NOT NULL, enabled BOOLEAN NOT NULL DEFAULT FALSE,
 revision BIGINT NOT NULL DEFAULT 1, document MEDIUMTEXT NOT NULL, updated_at BIGINT NOT NULL,
 active_school VARCHAR(36) GENERATED ALWAYS AS (CASE WHEN enabled THEN school_id ELSE NULL END) STORED,
 UNIQUE(active_school), FOREIGN KEY(school_id) REFERENCES school(id)
);
CREATE TABLE timetable_room (
 plan_id VARCHAR(36) NOT NULL, place_id VARCHAR(36) NOT NULL, PRIMARY KEY(plan_id,place_id),
 FOREIGN KEY(plan_id) REFERENCES timetable_plan(id), FOREIGN KEY(place_id) REFERENCES campus_place(id)
);
CREATE TABLE health_issue (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, device_id VARCHAR(36) NOT NULL,
 rule_code VARCHAR(32) NOT NULL, severity VARCHAR(16) NOT NULL, state VARCHAR(16) NOT NULL,
 summary VARCHAR(256) NOT NULL, opened_at BIGINT NOT NULL, last_seen_at BIGINT NOT NULL,
 resolved_at BIGINT, acknowledged_by VARCHAR(128), acknowledged_at BIGINT,
 UNIQUE(device_id,rule_code), FOREIGN KEY(device_id) REFERENCES device(id),
 INDEX ix_health_school(school_id,state,last_seen_at)
);
CREATE TABLE health_issue_event (
 id VARCHAR(36) PRIMARY KEY, issue_id VARCHAR(36) NOT NULL, state VARCHAR(16) NOT NULL,
 actor VARCHAR(128) NOT NULL, created_at BIGINT NOT NULL, FOREIGN KEY(issue_id) REFERENCES health_issue(id)
);
CREATE TABLE storage_policy (
 school_id VARCHAR(36) PRIMARY KEY, backup_enabled BOOLEAN NOT NULL DEFAULT FALSE,
 retention_days INT NOT NULL DEFAULT 30, interval_hours INT NOT NULL DEFAULT 24,
 next_backup_at BIGINT, revision BIGINT NOT NULL DEFAULT 1, FOREIGN KEY(school_id) REFERENCES school(id)
);
CREATE TABLE local_backup (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, request_id VARCHAR(36) NOT NULL,
 state VARCHAR(16) NOT NULL, created_by VARCHAR(128) NOT NULL, created_at BIGINT NOT NULL,
 finished_at BIGINT, size_bytes BIGINT, sha256 CHAR(64), verified_at BIGINT,
 row_count BIGINT, error_code VARCHAR(64), UNIQUE(school_id,request_id),
 FOREIGN KEY(school_id) REFERENCES school(id), INDEX ix_backup_queue(state,created_at)
);
