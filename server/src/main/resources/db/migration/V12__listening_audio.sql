CREATE TABLE listening_audio (
 id VARCHAR(36) PRIMARY KEY,
 school_id VARCHAR(36) NOT NULL,
 name VARCHAR(100) NOT NULL,
 sha256 CHAR(64) NOT NULL,
 byte_size INT NOT NULL,
 created_at BIGINT NOT NULL,
 UNIQUE (school_id,sha256),
 FOREIGN KEY (school_id) REFERENCES school(id)
);

CREATE TABLE listening_audio_chunk (
 audio_id VARCHAR(36) NOT NULL,
 chunk_index INT NOT NULL,
 content_base64 MEDIUMTEXT NOT NULL,
 PRIMARY KEY (audio_id,chunk_index),
 FOREIGN KEY (audio_id) REFERENCES listening_audio(id)
);
