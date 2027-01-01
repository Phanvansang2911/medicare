-- Legacy/manual rows may lack a Hibernate optimistic-lock counter.
-- Preserve all assigned versions and initialize only missing counters.
UPDATE slots SET version = 0 WHERE version IS NULL;
UPDATE appointments SET version = 0 WHERE version IS NULL;
UPDATE deposit_payments SET version = 0 WHERE version IS NULL;

ALTER TABLE slots MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE appointments MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE deposit_payments MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;
