package com.example.medicare.repository;

import com.example.medicare.entity.QueueTicket;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface QueueTicketRepository extends JpaRepository<QueueTicket, Long> {
    Optional<QueueTicket> findByVisitId(Long visitId);
}
