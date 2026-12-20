-- MediCare Google Authentication
-- Apply once after backing up the intended database.
-- Existing accounts remain unchanged.
ALTER TABLE users
    ADD COLUMN google_sub VARCHAR(255)
        CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD CONSTRAINT uk_users_google_sub UNIQUE (google_sub);