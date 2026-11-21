CREATE TABLE automation_rule (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, name VARCHAR(80) NOT NULL,
 enabled BOOLEAN NOT NULL, definition TEXT NOT NULL, revision BIGINT NOT NULL DEFAULT 1,
 updated_by VARCHAR(128) NOT NULL, updated_at BIGINT NOT NULL,
 INDEX (school_id,enabled,id), FOREIGN KEY (school_id) REFERENCES school(id)
);
CREATE TABLE automation_run (
 id VARCHAR(36) PRIMARY KEY, rule_id VARCHAR(36) NOT NULL, device_id VARCHAR(36) NOT NULL,
 state VARCHAR(24) NOT NULL, reason VARCHAR(100), reminder_id VARCHAR(36) NOT NULL,
 action_task_id VARCHAR(36), due_at BIGINT, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL,
 latched BOOLEAN NOT NULL DEFAULT TRUE,
 INDEX (rule_id,device_id,latched), INDEX (rule_id,created_at,id),
 FOREIGN KEY (rule_id) REFERENCES automation_rule(id), FOREIGN KEY (device_id) REFERENCES device(id)
);
