package com.example.medicare.security;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
@Component
public class PasswordResetOtpHasher {
    private static final String ALGORITHM = "HmacSHA256";
    private static final String PREFIX = "hmac-v1:";
    private final SecretKeySpec key;
    public PasswordResetOtpHasher(
            @Value("${MEDICARE_PASSWORD_RESET_SECRET}") String secret
    ) {
        byte[] decoded = Base64.getDecoder().decode(secret);
        if (decoded.length < 32) {
            throw new IllegalArgumentException(
                    "Password reset secret must contain at least 32 bytes."
            );
        }
        this.key = new SecretKeySpec(decoded, ALGORITHM);
    }
    public String hash(
            Long userId,
            Instant createdAt,
            String otp
    ) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            String payload = "medicare-password-reset-v1:"
                    + userId + ":"
                    + createdAt.truncatedTo(ChronoUnit.MICROS)
                    + ":" + otp;
            byte[] digest = mac.doFinal(
                    payload.getBytes(StandardCharsets.UTF_8)
            );
            return PREFIX
                    + Base64.getUrlEncoder()
                            .withoutPadding()
                            .encodeToString(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(
                    "OTP hashing failed.", ex
            );
        }
    }
    public boolean matches(
            Long userId,
            Instant createdAt,
            String otp,
            String storedHash
    ) {
        if (storedHash == null
                || !storedHash.startsWith(PREFIX)
                || createdAt == null
                || otp == null) {
            return false;
        }
        String expected = hash(userId, createdAt, otp);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                storedHash.getBytes(StandardCharsets.UTF_8)
        );
    }
}