ALTER TABLE deposit_payment_attempts
    ADD COLUMN manual_reconcile BIT(1) NOT NULL DEFAULT b'0';
