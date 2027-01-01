package com.example.medicare.repository;

import com.example.medicare.entity.DepositRefund;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DepositRefundRepository extends JpaRepository<DepositRefund, Long> {
    boolean existsByReceiptId(Long receiptId);

    @EntityGraph(attributePaths = "receipt")
    List<DepositRefund> findByReceiptDepositIdOrderById(Long depositId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM DepositRefund r WHERE r.id = :id")
    Optional<DepositRefund> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            SELECT r.id FROM DepositRefund r
            WHERE r.receipt.deposit.provider = 'VNPAY' AND r.receipt.merchantCode = :merchant
              AND ((r.status IN ('REQUESTED','RECONCILING') AND r.nextActionAt <= :now)
                   OR (r.status = 'PROCESSING' AND r.lockedUntil <= :now))
            ORDER BY r.nextActionAt, r.id
            """)
    List<Long> findDueIds(@Param("merchant") String merchant, @Param("now") Instant now, Pageable limit);
}
