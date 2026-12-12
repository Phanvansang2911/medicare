-- MediCare V2 Sprint 2 Step 2: run manually ONLY on a backed-up development/production DB.
-- Do not run on medicare_test (Hibernate test profile creates its own schema).
CREATE TABLE IF NOT EXISTS visits (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    appointment_id BIGINT NOT NULL,
    patient_id BIGINT NOT NULL,
    doctor_id BIGINT NOT NULL,
    checked_in_by BIGINT NOT NULL,
    checked_in_at DATETIME(6) NOT NULL,
    status VARCHAR(20) NOT NULL,
    version BIGINT,
    CONSTRAINT uk_visit_appointment UNIQUE (appointment_id),
    CONSTRAINT fk_visit_appointment FOREIGN KEY (appointment_id) REFERENCES appointments(id),
    CONSTRAINT fk_visit_patient FOREIGN KEY (patient_id) REFERENCES patients(id),
    CONSTRAINT fk_visit_doctor FOREIGN KEY (doctor_id) REFERENCES doctors(id),
    CONSTRAINT fk_visit_checkin_user FOREIGN KEY (checked_in_by) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS queue_daily_counters (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    doctor_id BIGINT NOT NULL,
    queue_date DATE NOT NULL,
    last_number INT NOT NULL DEFAULT 0,
    CONSTRAINT uk_queue_daily_doctor_date UNIQUE (doctor_id, queue_date),
    CONSTRAINT fk_queue_daily_doctor FOREIGN KEY (doctor_id) REFERENCES doctors(id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS queue_tickets (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    visit_id BIGINT NOT NULL,
    doctor_id BIGINT NOT NULL,
    queue_date DATE NOT NULL,
    queue_number INT NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    version BIGINT,
    CONSTRAINT uk_queue_ticket_visit UNIQUE (visit_id),
    CONSTRAINT uk_queue_ticket_doctor_day_number UNIQUE (doctor_id, queue_date, queue_number),
    CONSTRAINT fk_queue_ticket_visit FOREIGN KEY (visit_id) REFERENCES visits(id),
    CONSTRAINT fk_queue_ticket_doctor FOREIGN KEY (doctor_id) REFERENCES doctors(id),
    INDEX idx_queue_ticket_doctor_day (doctor_id, queue_date, status)
) ENGINE=InnoDB;
