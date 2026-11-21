-- 心跳有独立持久化请求，业务 outbox 仍保持自身严格顺序。
CREATE TABLE cloud_heartbeat (
 id INT PRIMARY KEY, request_id VARCHAR(36) NOT NULL, body TEXT NOT NULL,
 created_at BIGINT NOT NULL, next_attempt_at BIGINT NOT NULL DEFAULT 0,
 attempts INT NOT NULL DEFAULT 0
);
ALTER TABLE cloud_binding ADD COLUMN notifications_supported BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX ix_delivery_due ON command_delivery(next_attempt_at,target_id);
CREATE INDEX ix_target_dispatch ON command_target(device_id,dispatch_allowed,status,seq);
