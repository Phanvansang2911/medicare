package com.example.medicare.service;

import com.example.medicare.entity.*;
import com.example.medicare.enums.*;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.QueueTicketRepository;
import com.example.medicare.repository.VisitRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;

/** Shared by reception and legacy doctor check-in, within an existing appointment transaction. */
@Service
@RequiredArgsConstructor
public class ClinicalRegistrationService {
    private final VisitRepository visitRepository;
    private final QueueTicketRepository ticketRepository;
    private final JdbcTemplate jdbc;

    public record Registration(Long visitId, Long ticketId, int queueNumber, Instant checkedInAt) {}

    @Transactional(propagation = Propagation.MANDATORY)
    public Registration createForArrivedAppointment(Appointment appointment, User operator) {
        if (appointment.getStatus() != AppointmentStatus.ARRIVED || operator == null) {
            throw new BusinessException(HttpStatus.CONFLICT, "Appointment is not ready for clinical registration");
        }
        LocalDate visitDate = appointment.getSlot().getSlotDate();
        if (!visitDate.equals(LocalDate.now())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Check-in is allowed only on the scheduled date");
        }
        // Visits are unique per appointment, enforced again by MySQL's unique constraint.
        Visit visit = visitRepository.saveAndFlush(Visit.builder()
                .appointment(appointment)
                .patient(appointment.getPatient())
                .doctor(appointment.getDoctor())
                .checkedInBy(operator)
                .checkedInAt(appointment.getArrivedAt())
                .status(VisitStatus.WAITING)
                .build());

        long doctorId = appointment.getDoctor().getId();
        // INSERT/UPDATE serializes every receptionist for the same doctor/day under InnoDB.
        // All statements run on the transaction-bound Spring JDBC connection.
        jdbc.update("""
                INSERT INTO queue_daily_counters (doctor_id, queue_date, last_number)
                VALUES (?, ?, 0)
                ON DUPLICATE KEY UPDATE last_number = last_number
                """, doctorId, visitDate);
        int updated = jdbc.update("""
                UPDATE queue_daily_counters SET last_number = last_number + 1
                WHERE doctor_id = ? AND queue_date = ?
                """, doctorId, visitDate);
        if (updated != 1) {
            throw new IllegalStateException("Could not reserve a daily queue number");
        }
        Integer number = jdbc.queryForObject("""
                SELECT last_number FROM queue_daily_counters
                WHERE doctor_id = ? AND queue_date = ?
                """, Integer.class, doctorId, visitDate);
        if (number == null || number < 1) {
            throw new IllegalStateException("Daily queue counter invalid");
        }
        QueueTicket ticket = ticketRepository.saveAndFlush(QueueTicket.builder()
                .visit(visit)
                .doctor(appointment.getDoctor())
                .queueDate(visitDate)
                .queueNumber(number)
                .status(QueueTicketStatus.WAITING)
                .build());
        return new Registration(visit.getId(), ticket.getId(), number, visit.getCheckedInAt());
    }
}
