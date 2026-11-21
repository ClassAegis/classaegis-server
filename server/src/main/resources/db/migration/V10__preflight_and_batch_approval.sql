CREATE TABLE preflight_run (
 id VARCHAR(36) PRIMARY KEY,
 school_id VARCHAR(36) NOT NULL,
 started_by VARCHAR(36) NOT NULL,
 request_id VARCHAR(36) NOT NULL,
 request_hash CHAR(64) NOT NULL,
 created_at BIGINT NOT NULL,
 definition TEXT NOT NULL,
 device_snapshot MEDIUMTEXT NOT NULL,
 info_task_id VARCHAR(36),
 audio_task_id VARCHAR(36),
 UNIQUE (school_id,started_by,request_id),
 INDEX (school_id,created_at,id),
 FOREIGN KEY (school_id) REFERENCES school(id),
 FOREIGN KEY (started_by) REFERENCES sys_user(id),
 FOREIGN KEY (info_task_id) REFERENCES command_task(id),
 FOREIGN KEY (audio_task_id) REFERENCES command_task(id)
);

CREATE TABLE batch_approval (
 id VARCHAR(36) PRIMARY KEY,
 school_id VARCHAR(36) NOT NULL,
 requested_by VARCHAR(36) NOT NULL,
 request_id VARCHAR(36) NOT NULL,
 request_hash CHAR(64) NOT NULL,
 device_snapshot MEDIUMTEXT NOT NULL,
 reason VARCHAR(500) NOT NULL,
 requested_at BIGINT NOT NULL,
 expires_at BIGINT NOT NULL,
 state VARCHAR(10) NOT NULL,
 reviewer_id VARCHAR(36),
 review_note VARCHAR(500),
 reviewed_at BIGINT,
 task_id VARCHAR(36) UNIQUE,
 UNIQUE (school_id,requested_by,request_id),
 INDEX (school_id,requested_at,id),
 CHECK (state IN ('PENDING','APPROVED','REJECTED')),
 FOREIGN KEY (school_id) REFERENCES school(id),
 FOREIGN KEY (requested_by) REFERENCES sys_user(id),
 FOREIGN KEY (reviewer_id) REFERENCES sys_user(id),
 FOREIGN KEY (task_id) REFERENCES command_task(id)
);

ALTER TABLE control_schedule_run ADD COLUMN preflight_run_id VARCHAR(36),
 ADD FOREIGN KEY (preflight_run_id) REFERENCES preflight_run(id);
