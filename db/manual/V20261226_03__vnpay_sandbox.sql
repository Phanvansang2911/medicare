-- Apply after both Phase 2 migrations. Existing payments and references are preserved.
ALTER TABLE deposit_payment_attempts
    ADD COLUMN checkout_ip VARCHAR(45) CHARACTER SET ascii COLLATE ascii_bin NULL;

ALTER TABLE deposit_refunds
    ADD COLUMN gateway_merchant_code VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD UNIQUE KEY uk_refund_gateway_txn (gateway_merchant_code, gateway_refund_no);

ALTER TABLE deposit_payment_events MODIFY COLUMN event_type ENUM(
    'HOLD_CREATED','HOLD_CANCELLED','HOLD_EXPIRED','ATTEMPT_CREATED',
    'RECEIPT_VERIFIED','REFUND_REQUESTED','LEGACY_REVIEW_REQUIRED',
    'PAYMENT_FAILED','REFUND_SENT','REFUND_RECONCILING','REFUND_COMPLETED','REFUND_FAILED'
) NOT NULL;
