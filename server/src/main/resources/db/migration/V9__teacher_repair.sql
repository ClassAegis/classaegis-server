ALTER TABLE sys_user DROP CHECK sys_user_chk_1,
 ADD CONSTRAINT chk_sys_user_role CHECK (role IN ('ADMIN','OPERATOR','AUDITOR','TEACHER'));

CREATE INDEX idx_work_order_reporter ON work_order(school_id,reporter_id,updated_at,id);
