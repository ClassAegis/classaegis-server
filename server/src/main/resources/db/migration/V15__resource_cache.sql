CREATE TABLE resource_cache_settings (
 school_id VARCHAR(36) PRIMARY KEY,
 revision BIGINT NOT NULL DEFAULT 1,
 quota_mb INT NOT NULL,
 max_mbps INT NOT NULL,
 concurrency INT NOT NULL,
 resume BOOLEAN NOT NULL,
 start_time CHAR(5) NOT NULL,
 end_time CHAR(5) NOT NULL,
 FOREIGN KEY (school_id) REFERENCES school(id)
);
CREATE TABLE resource_cache_file (
 school_id VARCHAR(36) NOT NULL,
 hash CHAR(64) NOT NULL,
 byte_size INT NOT NULL,
 names TEXT NOT NULL,
 hits BIGINT NOT NULL DEFAULT 0,
 created_at BIGINT NOT NULL,
 PRIMARY KEY(school_id,hash),
 FOREIGN KEY (school_id) REFERENCES school(id)
);
CREATE TABLE resource_cache_chunk (
 school_id VARCHAR(36) NOT NULL,
 hash CHAR(64) NOT NULL,
 chunk_index INT NOT NULL,
 content MEDIUMTEXT NOT NULL,
 PRIMARY KEY(school_id,hash,chunk_index),
 FOREIGN KEY(school_id,hash) REFERENCES resource_cache_file(school_id,hash) ON DELETE CASCADE
);
