package com.example.medicare.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Disabled by default; enable only after applying the production migration. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "medicare.outbox", name = "worker-enabled", havingValue = "true")
public class NotificationOutboxScheduler {
    private final NotificationOutboxWorker worker;

    @Scheduled(fixedDelayString = "${medicare.outbox.poll-delay-ms:30000}")
    public void poll() {
        try {
            worker.dispatchOnce();
        } catch (Exception e) {
            log.error("Outbox polling failed: {}", e.getMessage(), e);
        }
    }
}
