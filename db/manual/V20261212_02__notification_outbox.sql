-- MediCare V2 Sprint 1 Step 5 - manual migration, MySQL 8 / InnoDB.
-- Apply only after checking the target database and taking a backup.
-- Production uses Hibernate ddl-auto=validate; it WILL NOT create this table.
CREATE TABLE notification_outbox (
    id BIGINT NOT NULL AUTO_INCREMENT,
    event_key VARCHAR(160) NOT NULL,
    appointment_id BIGINT NOT NULL,
    recipient_email VARCHAR(320) NOT NULL,
    subject VARCHAR(200) NOT NULL,
    body TEXT NOT NULL,
    status VARCHAR(16) NOT NULL,
    attempt_count INT NOT NULL,
    next_attempt_at DATETIME(6) NOT NULL,
    locked_until DATETIME(6) NULL,
    claim_token VARCHAR(36) NULL,
    sent_at DATETIME(6) NULL,
    last_error VARCHAR(500) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_notification_outbox_event_key UNIQUE (event_key),
    INDEX idx_notification_outbox_due (status, next_attempt_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
-- After migration and SMTP configuration, set MEDICARE_OUTBOX_WORKER_ENABLED=true.
-- This worker provides at-least-once (not exactly-once) email delivery.
