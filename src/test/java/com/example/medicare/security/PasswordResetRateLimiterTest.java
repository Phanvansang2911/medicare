package com.example.medicare.security;
import com.example.medicare.exception.BusinessException;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import static com.example.medicare.security.PasswordResetRateLimiter.Action.*;
import static org.junit.jupiter.api.Assertions.*;
class PasswordResetRateLimiterTest {
    private final MutableClock clock = new MutableClock();
    private final PasswordResetRateLimiter limiter =
            new PasswordResetRateLimiter(clock);
    @Test
    void fiveForgotRequestsAreAllowed() {
        for (int i = 0; i < 5; i++) {
            assertDoesNotThrow(() ->
                    limiter.check(
                            FORGOT,
                            "patient@example.com",
                            "127.0.0.1"
                    )
            );
        }
    }
    @Test
    void sixthForgotRequestIsBlockedAcrossIps() {
        for (int i = 0; i < 5; i++) {
            limiter.check(
                    FORGOT,
                    "patient@example.com",
                    "ip-" + i
            );
        }
        assertThrows(
                BusinessException.class,
                () -> limiter.check(
                        FORGOT,
                        "PATIENT@example.com",
                        "another-ip"
                )
        );
    }
    @Test
    void ipLimitAppliesAcrossEmails() {
        for (int i = 0; i < 20; i++) {
            limiter.check(
                    FORGOT,
                    "user" + i + "@example.com",
                    "127.0.0.1"
            );
        }
        assertThrows(
                BusinessException.class,
                () -> limiter.check(
                        FORGOT,
                        "another@example.com",
                        "127.0.0.1"
                )
        );
    }
    @Test
    void emailLimitExpiresAfterWindow() {
        for (int i = 0; i < 5; i++) {
            limiter.check(
                    FORGOT,
                    "patient@example.com",
                    "127.0.0.1"
            );
        }
        clock.advance(3600);
        assertDoesNotThrow(() ->
                limiter.check(
                        FORGOT,
                        "patient@example.com",
                        "127.0.0.1"
                )
        );
    }
    @Test
    void verificationLimitCannotBeBypassedByChangingIp() {
        for (int i = 0; i < 5; i++) {
            limiter.check(
                    VERIFY,
                    "patient@example.com",
                    "ip-" + i
            );
        }
        assertThrows(
                BusinessException.class,
                () -> limiter.check(
                        VERIFY,
                        "patient@example.com",
                        "another-ip"
                )
        );
    }
    @Test
    void resetTokenRequestsAreLimited() {
        for (int i = 0; i < 10; i++) {
            limiter.check(
                    RESET,
                    "patient@example.com",
                    "127.0.0.1"
            );
        }
        assertThrows(
                BusinessException.class,
                () -> limiter.check(
                        RESET,
                        "patient@example.com",
                        "127.0.0.1"
                )
        );
    }
    @Test
    void actionsHaveIndependentLimits() {
        for (int i = 0; i < 5; i++) {
            limiter.check(
                    FORGOT,
                    "patient@example.com",
                    "127.0.0.1"
            );
        }
        assertDoesNotThrow(() ->
                limiter.check(
                        VERIFY,
                        "patient@example.com",
                        "127.0.0.1"
                )
        );
    }
    private static class MutableClock extends Clock {
        private Instant now =
                Instant.parse("2026-12-22T10:00:00Z");
        void advance(long seconds) {
            now = now.plusSeconds(seconds);
        }
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }
        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }
        @Override
        public Instant instant() {
            return now;
        }
    }
}