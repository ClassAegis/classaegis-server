CREATE TABLE feature_policy_revision (
 policy_id VARCHAR(36) NOT NULL,
 revision BIGINT NOT NULL,
 name VARCHAR(100) NOT NULL,
 enabled BOOLEAN NOT NULL,
 config MEDIUMTEXT NOT NULL,
 device_ids TEXT NOT NULL,
 updated_at BIGINT NOT NULL,
 updated_by VARCHAR(128) NOT NULL,
 restored_from BIGINT,
 note VARCHAR(200),
 PRIMARY KEY (policy_id,revision),
 FOREIGN KEY (policy_id) REFERENCES feature_policy(id)
);

INSERT INTO feature_policy_revision(policy_id,revision,name,enabled,config,device_ids,updated_at,updated_by)
SELECT id,revision,name,enabled,config,device_ids,updated_at,updated_by FROM feature_policy;
