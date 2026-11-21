ALTER TABLE device_asset
 ADD COLUMN purchased_at DATE,
 ADD COLUMN warranty_until DATE,
 ADD COLUMN supplier VARCHAR(80) NOT NULL DEFAULT '',
 ADD COLUMN purchase_cost DECIMAL(12,2),
 ADD COLUMN lifecycle_state VARCHAR(8) NOT NULL DEFAULT 'IN_USE',
 ADD COLUMN lifecycle_revision BIGINT NOT NULL DEFAULT 0,
 ADD CONSTRAINT chk_asset_lifecycle_state CHECK (lifecycle_state IN ('IN_USE','REPAIR','RETIRED'));

CREATE TABLE device_asset_event (
 device_id VARCHAR(36) NOT NULL,
 revision BIGINT NOT NULL,
 request_id CHAR(36) NOT NULL,
 event_type VARCHAR(8) NOT NULL,
 state_after VARCHAR(8) NOT NULL,
 note VARCHAR(500) NOT NULL,
 actor_id VARCHAR(36) NOT NULL,
 created_at BIGINT NOT NULL,
 PRIMARY KEY (device_id,revision),
 UNIQUE (device_id,request_id),
 FOREIGN KEY (device_id) REFERENCES device_asset(device_id),
 FOREIGN KEY (actor_id) REFERENCES sys_user(id),
 CHECK (event_type IN ('REPAIR','RETURN','PART','RETIRE')),
 CHECK (state_after IN ('IN_USE','REPAIR','RETIRED'))
);

CREATE INDEX ix_work_order_asset_history ON work_order(school_id,device_id,updated_at,id);
