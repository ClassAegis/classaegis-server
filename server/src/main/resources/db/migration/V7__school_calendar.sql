CREATE TABLE school_calendar (
 id VARCHAR(36) PRIMARY KEY,
 school_id VARCHAR(36) NOT NULL,
 calendar_date DATE NOT NULL,
 name VARCHAR(80) NOT NULL,
 kind VARCHAR(10) NOT NULL,
 source_day INT,
 start_time CHAR(5),
 end_time CHAR(5),
 note VARCHAR(400) NOT NULL DEFAULT '',
 revision BIGINT NOT NULL DEFAULT 0,
 UNIQUE (school_id, calendar_date),
 FOREIGN KEY (school_id) REFERENCES school(id),
 CHECK (kind IN ('HOLIDAY','MAKEUP','EXAM','CUSTOM'))
);
