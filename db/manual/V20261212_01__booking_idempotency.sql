-- MANUAL production migration for MediCare V2 Sprint 1 Step 3.
-- Apply through a reviewed migration/deployment process BEFORE starting
-- the application with spring.jpa.hibernate.ddl-auto=validate.
-- NEVER apply against a DB you did not intend to change.
CREATE TABLE booking_idempotency (
    id BIGINT NOT NULL AUTO_INCREMENT,
    patient_id BIGINT NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    appointment_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_booking_idempotency_patient_key UNIQUE (patient_id, idempotency_key)
) ENGINE=InnoDB;

-- Keep keys long enough for reliable client retries. Implement safe archival
-- and retention/cleanup policy before large-scale production traffic.