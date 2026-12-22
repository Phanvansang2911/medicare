package com.example.medicare.security;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.Base64;
import static org.junit.jupiter.api.Assertions.*;
class PasswordResetOtpHasherTest {
    private static final String SECRET =
            Base64.getEncoder().encodeToString(new byte[32]);
    private static final Instant CREATED_AT =
            Instant.parse("2026-12-22T10:00:00.123456Z");
    private final PasswordResetOtpHasher hasher =
            new PasswordResetOtpHasher(SECRET);
    @Test
    void correctOtpMatches() {
        String hash = hasher.hash(1L, CREATED_AT, "083621");
        assertTrue(
                hasher.matches(1L, CREATED_AT, "083621", hash)
        );
    }
    @Test
    void wrongOtpIsRejected() {
        String hash = hasher.hash(1L, CREATED_AT, "083621");
        assertFalse(
                hasher.matches(1L, CREATED_AT, "083622", hash)
        );
    }
    @Test
    void otpCannotBeReusedForAnotherUser() {
        String hash = hasher.hash(1L, CREATED_AT, "083621");
        assertFalse(
                hasher.matches(2L, CREATED_AT, "083621", hash)
        );
    }
    @Test
    void otpCannotBeReusedForAnotherIssueTime() {
        String hash = hasher.hash(1L, CREATED_AT, "083621");
        assertFalse(
                hasher.matches(
                        1L,
                        CREATED_AT.plusSeconds(60),
                        "083621",
                        hash
                )
        );
    }
    @Test
    void shortSecretIsRejected() {
        String weakSecret = Base64.getEncoder()
                .encodeToString(new byte[8]);
        assertThrows(
                IllegalArgumentException.class,
                () -> new PasswordResetOtpHasher(weakSecret)
        );
    }
}