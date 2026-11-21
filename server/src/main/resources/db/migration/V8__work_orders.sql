CREATE TABLE work_order (
 id VARCHAR(36) PRIMARY KEY,
 school_id VARCHAR(36) NOT NULL,
 device_id VARCHAR(36) NOT NULL,
 reporter_id VARCHAR(36) NOT NULL,
 assignee_id VARCHAR(36),
 request_id VARCHAR(36) NOT NULL,
 request_hash CHAR(64) NOT NULL,
 title VARCHAR(100) NOT NULL,
 description VARCHAR(1500) NOT NULL,
 priority VARCHAR(6) NOT NULL,
 state VARCHAR(12) NOT NULL,
 revision BIGINT NOT NULL DEFAULT 0,
 created_at BIGINT NOT NULL,
 updated_at BIGINT NOT NULL,
 UNIQUE (school_id, reporter_id, request_id),
 INDEX ix_work_order_list (school_id, updated_at, id),
 INDEX ix_work_order_state (school_id, state),
 FOREIGN KEY (school_id) REFERENCES school(id),
 FOREIGN KEY (device_id) REFERENCES device(id),
 FOREIGN KEY (reporter_id) REFERENCES sys_user(id),
 FOREIGN KEY (assignee_id) REFERENCES sys_user(id),
 CHECK (priority IN ('NORMAL','HIGH')),
 CHECK (state IN ('NEW','ASSIGNED','IN_PROGRESS','RESOLVED','CLOSED'))
);
CREATE TABLE work_order_event (
 ticket_id VARCHAR(36) NOT NULL,
 revision BIGINT NOT NULL,
 actor_id VARCHAR(36) NOT NULL,
 state VARCHAR(12) NOT NULL,
 note VARCHAR(500) NOT NULL,
 created_at BIGINT NOT NULL,
 PRIMARY KEY (ticket_id,revision),
 FOREIGN KEY (ticket_id) REFERENCES work_order(id),
 FOREIGN KEY (actor_id) REFERENCES sys_user(id)
);
CREATE TABLE work_order_photo (
 id VARCHAR(36) PRIMARY KEY,
 ticket_id VARCHAR(36) NOT NULL,
 name VARCHAR(100) NOT NULL,
 mime VARCHAR(10) NOT NULL,
 content_base64 MEDIUMTEXT NOT NULL,
 byte_size INT NOT NULL,
 FOREIGN KEY (ticket_id) REFERENCES work_order(id),
 CHECK (mime IN ('image/png','image/jpeg'))
);
