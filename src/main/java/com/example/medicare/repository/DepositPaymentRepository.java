package com.example.medicare.repository;
import com.example.medicare.entity.DepositPayment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import java.util.List;
import java.time.Instant;
import com.example.medicare.enums.DepositStatus;
import org.springframework.data.domain.Pageable;
public interface DepositPaymentRepository
        extends JpaRepository<DepositPayment, Long> {
    Optional<DepositPayment> findByAppointmentId(Long appointmentId);
    List<DepositPayment> findByAppointmentIdIn(List<Long> appointmentIds);
    Optional<DepositPayment> findByOrderCode(Long orderCode);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT p FROM DepositPayment p
        WHERE p.orderCode = :orderCode
        """)
    Optional<DepositPayment> findByOrderCodeForUpdate(
        @Param("orderCode") Long orderCode
    );
    @Query("""
        SELECT p.appointment.id FROM DepositPayment p
        WHERE p.status = :status
          AND p.expiresAt <= :now
          AND p.appointment.status = 'PENDING_PAYMENT'
        ORDER BY p.expiresAt ASC, p.id ASC
        """)
    List<Long> findExpiredAppointmentIds(
        @Param("status") DepositStatus status,
        @Param("now") Instant now,
        Pageable pageable
    );
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM DepositPayment p WHERE p.id = :id")
    Optional<DepositPayment> findByIdForUpdate(
        @Param("id") Long id
    );
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT p FROM DepositPayment p
        WHERE p.appointment.id = :appointmentId
        """)
    Optional<DepositPayment> findByAppointmentIdForUpdate(
        @Param("appointmentId") Long appointmentId
    );
}
