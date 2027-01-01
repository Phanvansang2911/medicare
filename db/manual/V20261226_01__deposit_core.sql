-- Baseline: verified MediCare schema with deposit hold DDL already present.
ALTER TABLE appointments MODIFY COLUMN expires_at DATETIME(6) NULL DEFAULT NULL;

ALTER TABLE deposit_payments
    MODIFY COLUMN order_code BIGINT NULL DEFAULT NULL,
    ADD COLUMN policy_snapshot JSON NULL,
    ADD CONSTRAINT chk_deposit_policy_object
        CHECK (policy_snapshot IS NULL OR JSON_TYPE(policy_snapshot) = 'OBJECT');

CREATE TABLE deposit_payment_attempts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    deposit_payment_id BIGINT NOT NULL,
    merchant_code VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    txn_ref VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status ENUM('PENDING','SUCCEEDED','FAILED','EXPIRED','CANCELLED') NOT NULL,
    gateway_created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    next_reconcile_at DATETIME(6) NULL,
    UNIQUE KEY uk_attempt_merchant_ref (merchant_code, txn_ref),
    UNIQUE KEY uk_attempt_deposit_identity (deposit_payment_id, id, merchant_code),
    KEY idx_attempt_reconcile_due (status, next_reconcile_at),
    CONSTRAINT fk_deposit_attempt_payment
        FOREIGN KEY (deposit_payment_id) REFERENCES deposit_payments(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE deposit_receipts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    attempt_id BIGINT NOT NULL,
    deposit_payment_id BIGINT NOT NULL,
    merchant_code VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    gateway_transaction_no VARCHAR(15) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    amount_vnd BIGINT NOT NULL,
    gateway_paid_at DATETIME(6) NULL,
    verified_at DATETIME(6) NOT NULL,
    disposition ENUM('APPLIED','LATE','AMOUNT_MISMATCH','EXTRA_PAYMENT') NOT NULL,
    applied_deposit_id BIGINT GENERATED ALWAYS AS (
        CASE WHEN disposition = 'APPLIED' THEN deposit_payment_id ELSE NULL END
    ) STORED,
    UNIQUE KEY uk_receipt_gateway_txn (merchant_code, gateway_transaction_no),
    UNIQUE KEY uk_receipt_applied_deposit (applied_deposit_id),
    CONSTRAINT fk_receipt_attempt_identity
        FOREIGN KEY (deposit_payment_id, attempt_id, merchant_code)
        REFERENCES deposit_payment_attempts(deposit_payment_id, id, merchant_code),
    CONSTRAINT chk_receipt_amount_positive CHECK (amount_vnd > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE deposit_refunds (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    receipt_id BIGINT NOT NULL,
    reason_code ENUM('PATIENT_CANCELLED','DOCTOR_REJECTED','CONFIRMATION_EXPIRED',
                     'LATE_PAYMENT','AMOUNT_MISMATCH','EXTRA_PAYMENT') NOT NULL,
    status ENUM('REQUESTED','PROCESSING','RECONCILING','REFUNDED','FAILED') NOT NULL,
    current_request_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL,
    gateway_refund_no VARCHAR(15) CHARACTER SET ascii COLLATE ascii_bin NULL,
    next_action_at DATETIME(6) NULL,
    claim_token VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    locked_until DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    refunded_at DATETIME(6) NULL,
    UNIQUE KEY uk_deposit_refund_receipt (receipt_id),
    UNIQUE KEY uk_deposit_refund_request (current_request_id),
    KEY idx_deposit_refund_due (status, next_action_at),
    CONSTRAINT fk_deposit_refund_receipt
        FOREIGN KEY (receipt_id) REFERENCES deposit_receipts(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE deposit_payment_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    deposit_payment_id BIGINT NOT NULL,
    event_key VARCHAR(191) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_type ENUM('HOLD_CREATED','HOLD_CANCELLED','HOLD_EXPIRED','ATTEMPT_CREATED',
                    'RECEIPT_VERIFIED','REFUND_REQUESTED','LEGACY_REVIEW_REQUIRED') NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    UNIQUE KEY uk_deposit_payment_event (deposit_payment_id, event_key),
    CONSTRAINT fk_deposit_event_payment
        FOREIGN KEY (deposit_payment_id) REFERENCES deposit_payments(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
