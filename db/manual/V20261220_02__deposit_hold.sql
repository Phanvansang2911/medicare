-- MediCare Sprint 4 - Deposit Hold
-- MySQL 8.0
-- LEGACY BASELINE ONLY. Do not execute on an existing Sprint 4 schema.
ALTER TABLE appointments
    MODIFY COLUMN status ENUM(
        'ARRIVED',
        'CANCELLED',
        'COMPLETED',
        'CONFIRMED',
        'EXPIRED',
        'NO_SHOW',
        'PENDING',
        'REJECTED',
        'PENDING_PAYMENT'
    ) NOT NULL;
ALTER TABLE appointment_status_history
    MODIFY COLUMN from_status ENUM(
        'ARRIVED',
        'CANCELLED',
        'COMPLETED',
        'CONFIRMED',
        'EXPIRED',
        'NO_SHOW',
        'PENDING',
        'REJECTED',
        'PENDING_PAYMENT'
    ) NULL,
    MODIFY COLUMN to_status ENUM(
        'ARRIVED',
        'CANCELLED',
        'COMPLETED',
        'CONFIRMED',
        'EXPIRED',
        'NO_SHOW',
        'PENDING',
        'REJECTED',
        'PENDING_PAYMENT'
    ) NOT NULL;
-- Keep the correct foreign key referencing patients.id.
-- Preserve the existing patient foreign key.
-- Permit rebooking after cancellation or expiration,
-- while preserving uniqueness for active/consumed slots.
ALTER TABLE appointments ADD INDEX idx_appt_slot_fk (slot_id);

ALTER TABLE appointments
    DROP INDEX uk_appointment_slot,
    DROP INDEX uq_appointments_active_slot,
    MODIFY COLUMN active_slot_id BIGINT
        GENERATED ALWAYS AS (
            CASE
                WHEN status IN (
                    'PENDING_PAYMENT',
                    'PENDING',
                    'CONFIRMED',
                    'ARRIVED',
                    'COMPLETED',
                    'NO_SHOW'
                )
                THEN slot_id
                ELSE NULL
            END
        ) STORED,
    ADD UNIQUE KEY uq_appointments_active_slot (active_slot_id);
CREATE TABLE deposit_payments (
    id BIGINT NOT NULL AUTO_INCREMENT,
    appointment_id BIGINT NOT NULL,
    order_code BIGINT NOT NULL,
    amount BIGINT NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'VND',
    status ENUM(
        'PENDING',
        'PAID',
        'EXPIRED',
        'CANCELLED',
        'REVIEW_REQUIRED',
        'REFUNDED'
    ) NOT NULL,
    provider VARCHAR(20) NOT NULL,
    payment_link_id VARCHAR(100) NULL,
    transaction_reference VARCHAR(150) NULL,
    received_amount BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    paid_at DATETIME(6) NULL,
    refunded_at DATETIME(6) NULL,
    review_reason VARCHAR(255) NULL,
    version BIGINT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_deposit_appointment
        UNIQUE (appointment_id),
    CONSTRAINT uk_deposit_order_code
        UNIQUE (order_code),
    CONSTRAINT fk_deposit_appointment
        FOREIGN KEY (appointment_id)
        REFERENCES appointments(id),
    CONSTRAINT chk_deposit_amount
        CHECK (amount > 0),
    CONSTRAINT chk_deposit_received_amount
        CHECK (received_amount IS NULL OR received_amount >= 0),
    INDEX idx_deposit_status_expiry (status, expires_at)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci;