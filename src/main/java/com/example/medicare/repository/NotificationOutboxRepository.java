package com.example.medicare.repository;

import com.example.medicare.entity.NotificationOutbox;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface NotificationOutboxRepository extends JpaRepository<NotificationOutbox, Long> {
    Optional<NotificationOutbox> findByEventKey(String eventKey);
}
