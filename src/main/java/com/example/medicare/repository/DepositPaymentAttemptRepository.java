package com.example.medicare.repository;

import com.example.medicare.entity.DepositPaymentAttempt;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.time.Instant;
import java.util.List;

public interface DepositPaymentAttemptRepository extends JpaRepository<DepositPaymentAttempt, Long> {
    @Query("""
            SELECT a.deposit.appointment.id FROM DepositPaymentAttempt a
            WHERE a.merchantCode = :merchant AND a.txnRef = :reference
            """)
    Optional<Long> findAppointmentId(@Param("merchant") String merchant, @Param("reference") String reference);

    Optional<DepositPaymentAttempt> findByMerchantCodeAndTxnRef(String merchant, String reference);

    Optional<DepositPaymentAttempt> findFirstByDepositIdAndStatusOrderByIdDesc(
            Long depositId, DepositPaymentAttempt.Status status);

    Optional<DepositPaymentAttempt> findFirstByDepositIdOrderByIdDesc(Long depositId);

    List<DepositPaymentAttempt> findByDepositIdOrderById(Long depositId);

    @Query("""
            SELECT a.id FROM DepositPaymentAttempt a WHERE a.merchantCode = :merchant
            AND a.status <> 'SUCCEEDED' AND a.nextReconcileAt <= :now
            ORDER BY a.nextReconcileAt, a.id
            """)
    List<Long> findDueIds(@Param("merchant") String merchant, @Param("now") Instant now, Pageable limit);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM DepositPaymentAttempt a WHERE a.id = :id")
    Optional<DepositPaymentAttempt> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            SELECT a.deposit.amount FROM DepositPaymentAttempt a
            WHERE a.merchantCode = :merchant AND a.txnRef = :reference
            """)
    Optional<Long> findExpectedAmount(@Param("merchant") String merchant, @Param("reference") String reference);
}
