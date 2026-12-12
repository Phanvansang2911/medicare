package com.example.medicare.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * At-least-once SMTP worker. Atomic claims prevent concurrent workers from
 * processing the same row during a valid lease; a crash after SMTP success but
 * before marking SENT can cause another email. Do not promise exactly-once.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationOutboxWorker {
    private final JdbcTemplate jdbc;
    private final EmailService emailService;

    @Value("${medicare.outbox.batch-size:20}")
    private int configuredBatchSize;

    @Value("${medicare.outbox.max-attempts:5}")
    private int configuredMaxAttempts;

    @Value("${medicare.outbox.lease-seconds:300}")
    private int configuredLeaseSeconds;

    @Value("${medicare.outbox.retry-base-seconds:30}")
    private int configuredRetryBaseSeconds;

    private record PendingEmail(String to, String subject, String body, int attempts) {}

    /** Suspend any caller's transaction: uncommitted events must not be sent. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public int dispatchOnce() {
        int batchSize = Math.max(1, Math.min(100, configuredBatchSize));
        List<Long> ids = jdbc.queryForList("""
                SELECT id FROM notification_outbox
                WHERE (status = 'PENDING' AND next_attempt_at <= UTC_TIMESTAMP(6))
                   OR (status = 'PROCESSING' AND locked_until <= UTC_TIMESTAMP(6))
                ORDER BY id ASC
                LIMIT ?
                """, Long.class, batchSize);
        int claims = 0;
        for (Long id : ids) {
            if (claimAndDeliver(id)) claims++;
        }
        return claims;
    }

    private boolean claimAndDeliver(Long id) {
        String claimToken = UUID.randomUUID().toString();
        int lease = Math.max(30, configuredLeaseSeconds);
        int claimed = jdbc.update("""
                UPDATE notification_outbox
                SET status = 'PROCESSING', attempt_count = attempt_count + 1,
                    claim_token = ?, locked_until = DATE_ADD(UTC_TIMESTAMP(6), INTERVAL ? SECOND),
                    updated_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND (
                    (status = 'PENDING' AND next_attempt_at <= UTC_TIMESTAMP(6))
                    OR (status = 'PROCESSING' AND locked_until <= UTC_TIMESTAMP(6))
                )
                """, claimToken, lease, id);
        if (claimed != 1) return false;

        int attempts = 1;
        try {
            PendingEmail email = jdbc.queryForObject("""
                    SELECT recipient_email, subject, body, attempt_count
                    FROM notification_outbox
                    WHERE id = ? AND claim_token = ?
                    """, (rs, rowNum) -> new PendingEmail(
                    rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4)),
                    id, claimToken);
            if (email == null) throw new IllegalStateException("Claimed outbox email missing");
            attempts = email.attempts();
            emailService.sendEmailStrict(email.to(), email.subject(), email.body());
            jdbc.update("""
                    UPDATE notification_outbox
                    SET status = 'SENT', sent_at = UTC_TIMESTAMP(6),
                        locked_until = NULL, claim_token = NULL, last_error = NULL,
                        updated_at = UTC_TIMESTAMP(6)
                    WHERE id = ? AND status = 'PROCESSING' AND claim_token = ?
                    """, id, claimToken);
        } catch (Exception ex) {
            int maxAttempts = Math.max(1, configuredMaxAttempts);
            boolean dead = attempts >= maxAttempts;
            int base = Math.max(1, configuredRetryBaseSeconds);
            long delay = Math.min(3600L, (long) base * (1L << Math.min(10, Math.max(0, attempts - 1))));
            String message = String.valueOf(ex.getMessage());
            if (message.length() > 500) message = message.substring(0, 500);
            jdbc.update("""
                    UPDATE notification_outbox
                    SET status = ?, next_attempt_at = DATE_ADD(UTC_TIMESTAMP(6), INTERVAL ? SECOND),
                        locked_until = NULL, claim_token = NULL, last_error = ?,
                        updated_at = UTC_TIMESTAMP(6)
                    WHERE id = ? AND status = 'PROCESSING' AND claim_token = ?
                    """, dead ? "DEAD" : "PENDING", delay, message, id, claimToken);
            log.warn("Outbox email {} failed (attempt {}, dead={}): {}", id, attempts, dead, message);
        }
        return true;
    }
}
