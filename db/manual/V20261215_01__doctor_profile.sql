-- MediCare Doctor Profile Management
-- Apply once to the intended database.
-- Existing doctor records are preserved.
ALTER TABLE doctors
    ADD COLUMN avatar_url VARCHAR(500) NULL,
    ADD COLUMN practice_start_year INT NULL,
    ADD COLUMN education TEXT NULL,
    ADD COLUMN work_experience TEXT NULL,
    ADD COLUMN expertise TEXT NULL;
