package com.example.medicare.repository;

import com.example.medicare.entity.QueueTicket;
import com.example.medicare.enums.QueueTicketStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Optional;

public interface QueueTicketRepository extends JpaRepository<QueueTicket, Long> {
    Optional<QueueTicket> findByVisitId(Long visitId);

    @EntityGraph(attributePaths = {
            "visit", "visit.appointment", "visit.patient", "visit.patient.user",
            "doctor", "doctor.user"
    })
    @Query(value = """
            SELECT t FROM QueueTicket t
            WHERE t.doctor.id = :doctorId
              AND t.queueDate = :queueDate
              AND (:status IS NULL OR t.status = :status)
            ORDER BY t.queueNumber ASC, t.id ASC
            """,
            countQuery = """
            SELECT COUNT(t) FROM QueueTicket t
            WHERE t.doctor.id = :doctorId
              AND t.queueDate = :queueDate
              AND (:status IS NULL OR t.status = :status)
            """)
    Page<QueueTicket> findQueueForDoctorAndDate(@Param("doctorId") Long doctorId,
                                                 @Param("queueDate") LocalDate queueDate,
                                                 @Param("status") QueueTicketStatus status,
                                                 Pageable pageable);

    /** Current locking read prevents stale MySQL REPEATABLE READ snapshots after contention. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM QueueTicket t WHERE t.id = :id")
    Optional<QueueTicket> findByIdForUpdate(@Param("id") Long id);
}
