-- MediCare V2 Sprint 2 Step 4 - Doctor Visit Workflow.
-- Run ONCE manually after V20261212_03__visit_queue_checkin.sql.
-- Back up the target database and verify it is the intended environment.
-- Do not run on medicare_test: integration tests create/drop their own schema.
ALTER TABLE visits
    ADD COLUMN started_at DATETIME(6) NULL,
    ADD COLUMN completed_at DATETIME(6) NULL,
    ADD COLUMN doctor_note TEXT NULL;
