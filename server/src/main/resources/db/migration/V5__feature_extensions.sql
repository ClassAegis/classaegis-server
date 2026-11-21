CREATE TABLE feature_policy (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, feature VARCHAR(24) NOT NULL,
 name VARCHAR(100) NOT NULL, enabled BOOLEAN NOT NULL, config MEDIUMTEXT NOT NULL, device_ids TEXT NOT NULL,
 revision BIGINT NOT NULL DEFAULT 1, queued_revision BIGINT NOT NULL DEFAULT 0,
 updated_at BIGINT NOT NULL, updated_by VARCHAR(128) NOT NULL,
 FOREIGN KEY (school_id) REFERENCES school(id), INDEX ix_feature_policy (school_id,feature,updated_at)
);
CREATE TABLE feature_request (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, actor VARCHAR(128) NOT NULL,
 request_id VARCHAR(36) NOT NULL, request_hash CHAR(64) NOT NULL, action VARCHAR(40) NOT NULL,
 task_id VARCHAR(36), response MEDIUMTEXT NOT NULL, secret_cipher TEXT, expires_at BIGINT NOT NULL,
 created_at BIGINT NOT NULL, UNIQUE (school_id,actor,request_id),
 FOREIGN KEY (school_id) REFERENCES school(id), FOREIGN KEY (task_id) REFERENCES command_task(id)
);
CREATE TABLE feature_report (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, device_id VARCHAR(36) NOT NULL,
 kind VARCHAR(24) NOT NULL, request_hash CHAR(64) NOT NULL, body MEDIUMTEXT NOT NULL,
 occurred_at BIGINT NOT NULL, received_at BIGINT NOT NULL,
 FOREIGN KEY (school_id) REFERENCES school(id), FOREIGN KEY (device_id) REFERENCES device(id),
 INDEX ix_feature_reports (school_id,kind,occurred_at,id), INDEX ix_feature_device_report (device_id,kind,occurred_at)
);
CREATE TABLE feature_inventory (
 device_id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, report_id VARCHAR(36) NOT NULL,
 generation_at BIGINT NOT NULL, platform VARCHAR(16) NOT NULL, os_version VARCHAR(128) NOT NULL,
 license_status VARCHAR(24) NOT NULL, apps MEDIUMTEXT NOT NULL,
 FOREIGN KEY (school_id) REFERENCES school(id), FOREIGN KEY (device_id) REFERENCES device(id)
);
CREATE TABLE feature_risk_review (
 report_id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, decision VARCHAR(20) NOT NULL,
 note VARCHAR(500) NOT NULL, actor VARCHAR(128) NOT NULL, created_at BIGINT NOT NULL,
 FOREIGN KEY (report_id) REFERENCES feature_report(id), FOREIGN KEY (school_id) REFERENCES school(id)
);
CREATE TABLE feature_alert (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, user_id VARCHAR(36) NOT NULL,
 report_id VARCHAR(36) NOT NULL, level VARCHAR(8) NOT NULL, read_at BIGINT, created_at BIGINT NOT NULL,
 UNIQUE (user_id,report_id), FOREIGN KEY (school_id) REFERENCES school(id),
 FOREIGN KEY (user_id) REFERENCES sys_user(id), FOREIGN KEY (report_id) REFERENCES feature_report(id)
);
CREATE TABLE feature_teacher (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, user_id VARCHAR(36),
 name VARCHAR(64) NOT NULL, subject VARCHAR(64) NOT NULL, appointments TEXT NOT NULL,
 sync_enabled BOOLEAN NOT NULL, revision BIGINT NOT NULL DEFAULT 1, updated_at BIGINT NOT NULL,
 UNIQUE (school_id,user_id), FOREIGN KEY (school_id) REFERENCES school(id), FOREIGN KEY (user_id) REFERENCES sys_user(id)
);
CREATE TABLE feature_grant (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, teacher_id VARCHAR(36) NOT NULL,
 room_ids TEXT NOT NULL, actions TEXT NOT NULL, source VARCHAR(16) NOT NULL,
 expires_at BIGINT NOT NULL, revision BIGINT NOT NULL DEFAULT 1,
 FOREIGN KEY (school_id) REFERENCES school(id), FOREIGN KEY (teacher_id) REFERENCES feature_teacher(id),
 INDEX ix_feature_grants (school_id,teacher_id,source)
);
CREATE TABLE feature_profile (
 user_id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, config TEXT NOT NULL,
 revision BIGINT NOT NULL DEFAULT 1, FOREIGN KEY (school_id) REFERENCES school(id), FOREIGN KEY (user_id) REFERENCES sys_user(id)
);
CREATE TABLE feature_exit_request (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, device_id VARCHAR(36) NOT NULL,
 request_hash CHAR(64) NOT NULL, reason VARCHAR(200) NOT NULL, resource_id VARCHAR(128) NOT NULL,
 session_minutes INT NOT NULL, state VARCHAR(16) NOT NULL,
 expires_at BIGINT NOT NULL, created_at BIGINT NOT NULL, decided_by VARCHAR(128), decided_at BIGINT,
 consume_id VARCHAR(36), consumed_at BIGINT,
 FOREIGN KEY (school_id) REFERENCES school(id), FOREIGN KEY (device_id) REFERENCES device(id),
 INDEX ix_feature_exit (school_id,state,created_at)
);
