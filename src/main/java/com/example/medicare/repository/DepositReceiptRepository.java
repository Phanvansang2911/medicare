package com.example.medicare.repository;

import com.example.medicare.entity.DepositReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DepositReceiptRepository extends JpaRepository<DepositReceipt, Long> {
    Optional<DepositReceipt> findByMerchantCodeAndGatewayTransactionNo(String merchant, String transactionNo);
    Optional<DepositReceipt> findByDepositIdAndDisposition(Long depositId, DepositReceipt.Disposition disposition);
    List<DepositReceipt> findByDepositIdOrderById(Long depositId);
}
