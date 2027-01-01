package com.example.medicare.repository;

import com.example.medicare.entity.DepositPaymentEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DepositPaymentEventRepository extends JpaRepository<DepositPaymentEvent, Long> {
    boolean existsByDepositIdAndEventKey(Long depositId, String eventKey);
    List<DepositPaymentEvent> findByDepositIdOrderById(Long depositId);
}
