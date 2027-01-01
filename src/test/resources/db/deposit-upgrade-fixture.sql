-- Only for the verified disposable medicare_phase2_upgrade schema.
INSERT INTO users(id,email,password_hash,full_name,role,status) VALUES
    (9001,'fixture-patient@example.test','fixture','Fixture Patient','PATIENT','ACTIVE'),
    (9002,'fixture-doctor@example.test','fixture','Fixture Doctor','DOCTOR','ACTIVE');
INSERT INTO patients(id,user_id) VALUES (9001,9001);
INSERT INTO specialties(id,name,active) VALUES (9001,'Fixture Specialty',1);
INSERT INTO doctors(id,user_id,specialty_id,active) VALUES (9001,9002,9001,1);
INSERT INTO slots(id,doctor_id,slot_date,start_time,end_time,status) VALUES
    (9001,9001,'2031-05-06','09:00:00','09:30:00','BOOKED');
INSERT INTO appointments(id,patient_id,doctor_id,slot_id,status,booked_at,expires_at) VALUES
    (9001,9001,9001,9001,'PENDING_PAYMENT','2031-05-05 08:00:00','2031-05-05 08:15:00');
INSERT INTO deposit_payments(id,appointment_id,order_code,amount,currency,status,provider,
    payment_link_id,transaction_reference,created_at,expires_at)
VALUES (9001,9001,717171,50000,'VND','PENDING','PAYOS','fixture-link','fixture-reference',
    '2031-05-05 08:00:00','2031-05-05 08:15:00');
