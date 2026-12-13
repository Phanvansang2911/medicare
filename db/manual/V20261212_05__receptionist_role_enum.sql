-- MediCare V2 Sprint 2: Add RECEPTIONIST role.
-- Run once after a database backup.
ALTER TABLE users
    MODIFY COLUMN role
    ENUM('ADMIN','DOCTOR','PATIENT','RECEPTIONIST')
    NOT NULL;
