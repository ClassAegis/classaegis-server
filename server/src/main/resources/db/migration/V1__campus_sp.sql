CREATE TABLE school (
 id VARCHAR(36) PRIMARY KEY, code VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL UNIQUE,
 name VARCHAR(128) NOT NULL, created_at BIGINT NOT NULL
);
CREATE TABLE sys_user (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, username VARCHAR(64) NOT NULL UNIQUE,
 password_hash VARCHAR(100) NOT NULL, display_name VARCHAR(128) NOT NULL,
 role VARCHAR(16) NOT NULL, enabled BOOLEAN NOT NULL DEFAULT TRUE, created_at BIGINT NOT NULL,
 FOREIGN KEY (school_id) REFERENCES school(id), CHECK (role IN ('ADMIN','OPERATOR','AUDITOR'))
);
CREATE TABLE device_group (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, name VARCHAR(128) NOT NULL,
 parent_id VARCHAR(36), sort INT NOT NULL DEFAULT 0, FOREIGN KEY (school_id) REFERENCES school(id)
);
CREATE TABLE device (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL,
 sn VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
 name VARCHAR(128) NOT NULL, group_id VARCHAR(36), online BOOLEAN NOT NULL DEFAULT FALSE,
 last_seen_at BIGINT NOT NULL DEFAULT 0, state_ts BIGINT NOT NULL DEFAULT 0,
 agent_version VARCHAR(32) NOT NULL, protocol_version VARCHAR(16) NOT NULL,
 capabilities TEXT NOT NULL, metrics TEXT NOT NULL, next_seq BIGINT NOT NULL DEFAULT 0,
 activated_at BIGINT NOT NULL, UNIQUE (school_id, sn), FOREIGN KEY (school_id) REFERENCES school(id)
);
CREATE TABLE activation_code (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, code_hash CHAR(64) NOT NULL UNIQUE,
 expires_at BIGINT NOT NULL, used_at BIGINT, device_id VARCHAR(36), created_at BIGINT NOT NULL,
 FOREIGN KEY (school_id) REFERENCES school(id)
);
CREATE TABLE device_credential (
 device_id VARCHAR(36) PRIMARY KEY, secret_cipher TEXT NOT NULL, token_hash CHAR(64) NOT NULL UNIQUE,
 previous_token_hash CHAR(64), previous_valid_until BIGINT,
 rotation_response TEXT, rotation_at BIGINT,
 FOREIGN KEY (device_id) REFERENCES device(id)
);
CREATE TABLE command_task (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, type VARCHAR(64) NOT NULL,
 payload MEDIUMTEXT NOT NULL, origin VARCHAR(16) NOT NULL, created_by VARCHAR(128) NOT NULL,
 created_at BIGINT NOT NULL, expires_at BIGINT NOT NULL, execution_timeout_ms BIGINT NOT NULL,
 FOREIGN KEY (school_id) REFERENCES school(id)
);
CREATE TABLE command_target (
 id VARCHAR(36) PRIMARY KEY, task_id VARCHAR(36) NOT NULL, device_id VARCHAR(36) NOT NULL,
 msg_id CHAR(36) NOT NULL UNIQUE, seq BIGINT NOT NULL, status VARCHAR(16) NOT NULL,
 wire MEDIUMTEXT NOT NULL, cloud_command_id VARCHAR(36) UNIQUE, dispatch_allowed BOOLEAN NOT NULL,
 delivered_at BIGINT, executing_at BIGINT, finished_at BIGINT, result MEDIUMTEXT, error TEXT,
 created_at BIGINT NOT NULL, UNIQUE (device_id, seq), FOREIGN KEY (task_id) REFERENCES command_task(id),
 FOREIGN KEY (device_id) REFERENCES device(id), INDEX ix_target_state (status, created_at)
);
CREATE TABLE command_delivery (
 target_id VARCHAR(36) PRIMARY KEY, attempts INT NOT NULL DEFAULT 0,
 next_attempt_at BIGINT NOT NULL, last_error VARCHAR(128), FOREIGN KEY (target_id) REFERENCES command_target(id)
);
CREATE TABLE command_receipt (
 id VARCHAR(36) PRIMARY KEY, target_id VARCHAR(36) NOT NULL, event_hash CHAR(64) NOT NULL UNIQUE,
 status VARCHAR(16) NOT NULL, body MEDIUMTEXT NOT NULL, business_ts BIGINT NOT NULL, received_at BIGINT NOT NULL,
 FOREIGN KEY (target_id) REFERENCES command_target(id)
);
CREATE TABLE audit_log (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, actor VARCHAR(128) NOT NULL,
 action VARCHAR(64) NOT NULL, resource VARCHAR(128) NOT NULL, outcome VARCHAR(32) NOT NULL,
 request_id VARCHAR(64) NOT NULL, created_at BIGINT NOT NULL, INDEX ix_audit_created (created_at)
);
CREATE TABLE cloud_binding (
 id INT PRIMARY KEY, installation_id VARCHAR(36) NOT NULL, base_url VARCHAR(512),
 register_request_id VARCHAR(36) NOT NULL, register_body_cipher TEXT,
 tenant_id VARCHAR(128), school_id VARCHAR(128), sp_id VARCHAR(128), credentials_cipher TEXT,
 expires_at BIGINT, rotate_request_id VARCHAR(36), rotate_body_cipher TEXT,
 after_seq BIGINT NOT NULL DEFAULT 0, poll_after_ms BIGINT NOT NULL DEFAULT 30000,
 last_success_at BIGINT, last_error VARCHAR(128), connection_state VARCHAR(32) NOT NULL DEFAULT 'UNREGISTERED',
 next_control_at BIGINT NOT NULL DEFAULT 0, control_attempts INT NOT NULL DEFAULT 0
);
CREATE TABLE cloud_inbox (
 command_id VARCHAR(36) PRIMARY KEY, seq BIGINT NOT NULL UNIQUE, body MEDIUMTEXT NOT NULL,
 state VARCHAR(16) NOT NULL, target_id VARCHAR(36), reason VARCHAR(64),
 ack_request_id VARCHAR(36) NOT NULL, ack_body TEXT NOT NULL,
 attempts INT NOT NULL DEFAULT 0, next_attempt_at BIGINT NOT NULL DEFAULT 0,
 created_at BIGINT NOT NULL, accepted_at BIGINT,
 FOREIGN KEY (target_id) REFERENCES command_target(id)
);
CREATE TABLE cloud_outbox (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, request_id VARCHAR(36) NOT NULL UNIQUE,
 batch_id VARCHAR(36) NOT NULL UNIQUE, kind VARCHAR(32) NOT NULL, body MEDIUMTEXT NOT NULL,
 state VARCHAR(16) NOT NULL DEFAULT 'READY', attempts INT NOT NULL DEFAULT 0,
 next_attempt_at BIGINT NOT NULL DEFAULT 0, last_error VARCHAR(128), created_at BIGINT NOT NULL,
 INDEX ix_outbox_order (state, id)
);
