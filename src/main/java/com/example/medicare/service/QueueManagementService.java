package com.example.medicare.service;

import com.example.medicare.dto.QueueTicketResponse;
import com.example.medicare.entity.Doctor;
import com.example.medicare.entity.QueueTicket;
import com.example.medicare.enums.QueueTicketStatus;
import com.example.medicare.enums.Role;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.QueueTicketRepository;
import com.example.medicare.security.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
public class QueueManagementService {
    private final QueueTicketRepository tickets;
    private final CurrentUserService currentUserService;
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public Page<QueueTicketResponse> receptionQueue(Long doctorId, LocalDate date,
                                                      QueueTicketStatus status, int page, int size) {
        if (currentUserService.getCurrentUser().getRole() != Role.RECEPTIONIST) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Receptionist permission required");
        }
        return list(doctorId, date, status, page, size);
    }

    @Transactional(readOnly = true)
    public Page<QueueTicketResponse> doctorQueue(LocalDate date,
                                                  QueueTicketStatus status, int page, int size) {
        Doctor doctor = currentUserService.getCurrentDoctor();
        return list(doctor.getId(), date, status, page, size);
    }

    private Page<QueueTicketResponse> list(Long doctorId, LocalDate date,
                                           QueueTicketStatus status, int page, int size) {
        if (doctorId == null || doctorId <= 0 || date == null || page < 0 || size < 1 || size > 100) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "Invalid queue parameters (doctorId > 0, date required, page >= 0, size 1-100)");
        }
        return tickets.findQueueForDoctorAndDate(doctorId, date, status,
                        PageRequest.of(page, size))
                .map(QueueTicketResponse::from);
    }

    /**
     * Only one CALLED/SERVING ticket per doctor/day. All call-next operations and
     * check-ins serialize via the existing InnoDB queue_daily_counters row.
     * The locking JDBC SELECTs return CURRENT state, avoiding stale reads under
     * MySQL REPEATABLE READ. No new schema or migration is required.
     */
    @Transactional
    public QueueTicketResponse callNextForCurrentDoctor() {
        Doctor doctor = currentUserService.getCurrentDoctor();
        long doctorId = doctor.getId();
        LocalDate today = LocalDate.now();

        List<Long> counters = jdbc.query("""
                SELECT id FROM queue_daily_counters
                WHERE doctor_id = ? AND queue_date = ? FOR UPDATE
                """, (rs, row) -> rs.getLong(1), doctorId, today);
        if (counters.isEmpty()) {
            throw new BusinessException(HttpStatus.CONFLICT, "No waiting patients for today");
        }

        List<Long> active = jdbc.query("""
                SELECT id FROM queue_tickets
                WHERE doctor_id = ? AND queue_date = ?
                  AND status IN ('CALLED', 'SERVING')
                ORDER BY id LIMIT 1 FOR UPDATE
                """, (rs, row) -> rs.getLong(1), doctorId, today);
        if (!active.isEmpty()) {
            throw new BusinessException(HttpStatus.CONFLICT,
                    "Finish or resolve the current patient before calling next");
        }

        List<Long> waiting = jdbc.query("""
                SELECT id FROM queue_tickets
                WHERE doctor_id = ? AND queue_date = ? AND status = 'WAITING'
                ORDER BY queue_number ASC, id ASC LIMIT 1 FOR UPDATE
                """, (rs, row) -> rs.getLong(1), doctorId, today);
        if (waiting.isEmpty()) {
            throw new BusinessException(HttpStatus.CONFLICT, "No waiting patients for today");
        }

        QueueTicket ticket = tickets.findByIdForUpdate(waiting.get(0))
                .orElseThrow(() -> new BusinessException(HttpStatus.CONFLICT,
                        "Queue ticket changed; retry"));
        if (ticket.getStatus() != QueueTicketStatus.WAITING) {
            throw new BusinessException(HttpStatus.CONFLICT, "Queue ticket is no longer waiting");
        }
        ticket.setStatus(QueueTicketStatus.CALLED);
        tickets.saveAndFlush(ticket);
        // Visit stays WAITING until the doctor starts the consultation in Step 4.
        return QueueTicketResponse.from(ticket);
    }
}
