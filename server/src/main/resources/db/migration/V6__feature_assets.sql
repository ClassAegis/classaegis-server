CREATE TABLE feature_asset (
 id VARCHAR(36) PRIMARY KEY, school_id VARCHAR(36) NOT NULL, device_id VARCHAR(36),
 kind VARCHAR(24) NOT NULL, name VARCHAR(100) NOT NULL, mime VARCHAR(24) NOT NULL,
 content_base64 MEDIUMTEXT NOT NULL, byte_size INT NOT NULL, sha256 CHAR(64) NOT NULL,
 request_hash CHAR(64) NOT NULL, created_at BIGINT NOT NULL,
 FOREIGN KEY (school_id) REFERENCES school(id), FOREIGN KEY (device_id) REFERENCES device(id),
 INDEX ix_feature_assets (school_id,kind,created_at)
);
CREATE INDEX ix_feature_secret_expiry ON feature_request(expires_at,action);
