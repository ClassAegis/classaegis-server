-- 校内通知、配置和诊断均保留在 SP；不上传正文、原始日志或设备配置。
CREATE TABLE campus_notification (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, request_id VARCHAR(36) NOT NULL,
 request_hash CHAR(64) NOT NULL, task_id VARCHAR(36) NOT NULL, title VARCHAR(120) NOT NULL,
 body TEXT NOT NULL, priority VARCHAR(16) NOT NULL, mode VARCHAR(16) NOT NULL,
 ttl_seconds INT NOT NULL, expires_at BIGINT NOT NULL, quiet_override BOOLEAN NOT NULL,
 created_by VARCHAR(128) NOT NULL, created_at BIGINT NOT NULL,
 UNIQUE(school_id,request_id), FOREIGN KEY(school_id) REFERENCES school(id),
 FOREIGN KEY(task_id) REFERENCES command_task(id), INDEX ix_notice_created(school_id,created_at,id)
);
CREATE TABLE notification_template (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, name VARCHAR(128) NOT NULL,
 content TEXT NOT NULL, revision BIGINT NOT NULL, updated_at BIGINT NOT NULL,
 FOREIGN KEY(school_id) REFERENCES school(id)
);
CREATE TABLE notification_delivery (
 target_id VARCHAR(36) PRIMARY KEY, notification_id VARCHAR(36) NOT NULL,
 state VARCHAR(16) NOT NULL DEFAULT 'PENDING', state_ts BIGINT NOT NULL DEFAULT 0,
 FOREIGN KEY(target_id) REFERENCES command_target(id),
 FOREIGN KEY(notification_id) REFERENCES campus_notification(id)
);
CREATE TABLE notification_event (
 device_id VARCHAR(36) NOT NULL, event_id VARCHAR(36) NOT NULL, target_id VARCHAR(36) NOT NULL,
 state VARCHAR(16) NOT NULL, business_ts BIGINT NOT NULL, received_at BIGINT NOT NULL,
 event_hash CHAR(64) NOT NULL, PRIMARY KEY(device_id,event_id),
 FOREIGN KEY(target_id) REFERENCES notification_delivery(target_id),
 INDEX ix_notification_history(target_id,received_at,event_id)
);
CREATE TABLE device_configuration (
 device_id VARCHAR(36) PRIMARY KEY, revision BIGINT NOT NULL DEFAULT 0, desired TEXT NOT NULL,
 applied_revision BIGINT NOT NULL DEFAULT 0, observed TEXT NOT NULL,
 report_ts BIGINT NOT NULL DEFAULT 0, last_sync_at BIGINT NOT NULL DEFAULT 0,
 apply_error VARCHAR(256), updated_at BIGINT NOT NULL,
 FOREIGN KEY(device_id) REFERENCES device(id)
);
CREATE TABLE configuration_preview (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, actor VARCHAR(128) NOT NULL,
 snapshot MEDIUMTEXT NOT NULL, created_at BIGINT NOT NULL, expires_at BIGINT NOT NULL,
 applied_at BIGINT, result MEDIUMTEXT, FOREIGN KEY(school_id) REFERENCES school(id)
);
CREATE TABLE diagnostic_request (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, device_id VARCHAR(36) NOT NULL,
 task_id VARCHAR(36) NOT NULL, created_at BIGINT NOT NULL, expires_at BIGINT NOT NULL,
 FOREIGN KEY(device_id) REFERENCES device(id), FOREIGN KEY(task_id) REFERENCES command_task(id),
 INDEX ix_diagnostic_device(device_id,created_at)
);
CREATE TABLE diagnostic_report (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, device_id VARCHAR(36) NOT NULL,
 request_id VARCHAR(36) NOT NULL UNIQUE, content_hash CHAR(64) NOT NULL, summary VARCHAR(256) NOT NULL,
 report MEDIUMTEXT NOT NULL, size_bytes INT NOT NULL, created_at BIGINT NOT NULL,
 FOREIGN KEY(request_id) REFERENCES diagnostic_request(id),
 INDEX ix_diagnostic_created(school_id,created_at,id)
);
