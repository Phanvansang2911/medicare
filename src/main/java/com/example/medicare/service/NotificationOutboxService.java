package com.example.medicare.service;

import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.NotificationOutbox;
import com.example.medicare.repository.NotificationOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Must be invoked inside the same transaction that changes the appointment. */
@Service
@RequiredArgsConstructor
public class NotificationOutboxService {
    private final NotificationOutboxRepository repository;

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueueConfirmationEmail(Appointment appointment, String subject, String body) {
        repository.save(NotificationOutbox.builder()
                .eventKey("appointment-confirmed-email:" + appointment.getId() + ":v" + appointment.getVersion())
                .appointmentId(appointment.getId())
                .recipientEmail(appointment.getPatient().getUser().getEmail())
                .subject(subject)
                .body(body)
                .build());
    }
}
