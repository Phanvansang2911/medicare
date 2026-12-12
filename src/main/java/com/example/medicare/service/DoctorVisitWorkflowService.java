package com.example.medicare.service;

import com.example.medicare.dto.AppointmentResponse;
import com.example.medicare.dto.CompleteRequest;
import com.example.medicare.dto.DoctorVisitResponse;
import com.example.medicare.entity.*;
import com.example.medicare.enums.*;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.*;
import com.example.medicare.security.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * One shared state machine for the V2 Doctor Visit API and the legacy
 * /api/doctor/appointments/{id}/complete API.
 *
 * Lock order matches queue call-next: doctor/day counter -> queue ticket -> visit
 * -> appointment. All reads that decide transitions use CURRENT locking reads
 * (not stale REPEATABLE_READ snapshots) and commit/rollback in one transaction.
 */
@Service
@RequiredArgsConstructor
public class DoctorVisitWorkflowService {
    private final CurrentUserService currentUserService;
    private final VisitRepository visitRepository;
    private final QueueTicketRepository ticketRepository;
    private final AppointmentRepository appointmentRepository;
    private final AppointmentStatusHistoryRepository historyRepository;
    private final JdbcTemplate jdbc;

    @Transactional
    public DoctorVisitResponse start(Long visitId) {
        LockedVisit locked = lockVisitForCurrentDoctor(visitId);
        Visit visit = locked.visit();
        QueueTicket ticket = locked.ticket();
        Appointment appointment = locked.appointment();

        if (ticket.getStatus() != QueueTicketStatus.CALLED ||
                visit.getStatus() != VisitStatus.WAITING ||
                appointment.getStatus() != AppointmentStatus.ARRIVED) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Visit must be CALLED/WAITING with ARRIVED appointment before starting");
        }
        visit.setStatus(VisitStatus.IN_PROGRESS);
        visit.setStartedAt(Instant.now());
        ticket.setStatus(QueueTicketStatus.SERVING);
        visitRepository.saveAndFlush(visit);
        ticketRepository.saveAndFlush(ticket);
        return DoctorVisitResponse.from(visit, ticket, appointment);
    }

    @Transactional
    public DoctorVisitResponse complete(Long visitId, CompleteRequest request) {
        String note = validatedNote(request);
        LockedVisit locked = lockVisitForCurrentDoctor(visitId);
        Visit visit = locked.visit();
        QueueTicket ticket = locked.ticket();
        Appointment appointment = locked.appointment();

        if (ticket.getStatus() != QueueTicketStatus.SERVING ||
                visit.getStatus() != VisitStatus.IN_PROGRESS ||
                appointment.getStatus() != AppointmentStatus.ARRIVED) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Visit must be SERVING/IN_PROGRESS with ARRIVED appointment before completion");
        }
        if (!appointment.getStatus().canTransitionTo(AppointmentStatus.COMPLETED)) {
            throw new BusinessException(HttpStatus.CONFLICT, "Appointment cannot be completed");
        }
        Instant completedAt = Instant.now();
        visit.setStatus(VisitStatus.COMPLETED);
        visit.setCompletedAt(completedAt);
        visit.setDoctorNote(note);
        ticket.setStatus(QueueTicketStatus.DONE);
        appointment.setStatus(AppointmentStatus.COMPLETED);
        appointment.setCompletedAt(completedAt);
        appointment.setDoctorNote(note);
        historyRepository.save(AppointmentStatusHistory.builder()
                .appointment(appointment)
                .fromStatus(AppointmentStatus.ARRIVED)
                .toStatus(AppointmentStatus.COMPLETED)
                .changedBy(currentUserService.getCurrentUser())
                .note("Doctor completed clinical visit")
                .build());
        visitRepository.saveAndFlush(visit);
        ticketRepository.saveAndFlush(ticket);
        appointmentRepository.saveAndFlush(appointment);
        return DoctorVisitResponse.from(visit, ticket, appointment);
    }

    /** Keep the pre-existing doctor appointment completion API consistent with Visit/Queue. */
    @Transactional
    public AppointmentResponse completeForAppointment(Long appointmentId, CompleteRequest request) {
        if (appointmentId == null || appointmentId < 1) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "Invalid appointment ID");
        }
        // Immutable ID lookup only; all mutable statuses are re-read under locks below.
        List<Long> ids = jdbc.query("SELECT id FROM visits WHERE appointment_id = ?",
                (rs, i) -> rs.getLong(1), appointmentId);
        if (ids.isEmpty()) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "No checked-in Visit exists for this appointment");
        }
        DoctorVisitResponse result = complete(ids.get(0), request);
        Appointment appointment = appointmentRepository.findById(result.appointmentId()).orElseThrow();
        return AppointmentResponse.from(appointment);
    }

    private String validatedNote(CompleteRequest request) {
        if (request == null || request.doctorNote() == null ||
                request.doctorNote().isBlank() || request.doctorNote().length() > 4000) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "Doctor note is required and must be at most 4000 characters");
        }
        return request.doctorNote().trim();
    }

    private LockedVisit lockVisitForCurrentDoctor(Long visitId) {
        Doctor doctor = currentUserService.getCurrentDoctor();
        if (visitId == null || visitId < 1) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "Invalid visit ID");
        }
        LocalDate today = LocalDate.now();
        Long doctorId = doctor.getId();
        List<Long> counterIds = jdbc.query("""
                SELECT id FROM queue_daily_counters
                WHERE doctor_id = ? AND queue_date = ? FOR UPDATE
                """, (rs, i) -> rs.getLong(1), doctorId, today);
        if (counterIds.isEmpty()) {
            throw new BusinessException(HttpStatus.CONFLICT, "No clinical queue for this doctor today");
        }
        List<Long> ticketIds = jdbc.query("""
                SELECT id FROM queue_tickets
                WHERE visit_id = ? AND doctor_id = ? AND queue_date = ? FOR UPDATE
                """, (rs, i) -> rs.getLong(1), visitId, doctorId, today);
        if (ticketIds.isEmpty()) {
            // Do not reveal whether a visit belonging to another doctor exists.
            throw new BusinessException(HttpStatus.NOT_FOUND, "Clinical visit not found");
        }
        QueueTicket ticket = ticketRepository.findByIdForUpdate(ticketIds.get(0))
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Queue ticket not found"));
        Visit visit = visitRepository.findByIdForUpdate(visitId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Clinical visit not found"));
        if (!visit.getDoctor().getId().equals(doctorId) ||
                !ticket.getDoctor().getId().equals(doctorId)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "Clinical visit not found");
        }
        Appointment appointment = appointmentRepository.findByIdForUpdate(visit.getAppointment().getId())
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Appointment not found"));
        if (!appointment.getDoctor().getId().equals(doctorId)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "Clinical visit not found");
        }
        return new LockedVisit(visit, ticket, appointment);
    }

    private record LockedVisit(Visit visit, QueueTicket ticket, Appointment appointment) { }
}
