package com.example.medicare.security;
import com.example.medicare.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.security.SecureRandom;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
@Service
public class GoogleNonceService {
    private static final int MAX_PENDING = 2048;
    private static final long TTL_SECONDS = 300;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, PendingNonce> pending =
            new HashMap<>();
    public synchronized Challenge issue() {
        Instant now = Instant.now();
        pending.entrySet().removeIf(
                entry -> !entry.getValue()
                        .expiresAt().isAfter(now)
        );
        if (pending.size() >= MAX_PENDING) {
            throw new BusinessException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too many pending Google login requests"
            );
        }
        String nonce;
        do {
            nonce = randomValue();
        } while (pending.containsKey(nonce));
        String proof = randomValue();
        pending.put(
                nonce,
                new PendingNonce(
                        proof,
                        now.plusSeconds(TTL_SECONDS)
                )
        );
        return new Challenge(nonce, proof, TTL_SECONDS);
    }
    public synchronized void consume(
            String nonce,
            String proof) {
        if (nonce == null || proof == null
                || nonce.length() != 43
                || proof.length() != 43) {
            throw invalidNonce();
        }
        PendingNonce value = pending.get(nonce);
        if (value == null) {
            throw invalidNonce();
        }
        if (!value.expiresAt().isAfter(Instant.now())) {
            pending.remove(nonce);
            throw invalidNonce();
        }
        boolean matches = MessageDigest.isEqual(
                value.proof().getBytes(StandardCharsets.UTF_8),
                proof.getBytes(StandardCharsets.UTF_8)
        );
        if (!matches) {
            throw invalidNonce();
        }
        pending.remove(nonce);
    }
    private String randomValue() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }
    private BusinessException invalidNonce() {
        return new BusinessException(
                HttpStatus.UNAUTHORIZED,
                "Google login challenge is invalid or expired"
        );
    }
    private record PendingNonce(
            String proof,
            Instant expiresAt
    ) {}
    public record Challenge(
            String nonce,
            String proof,
            long expiresIn
    ) {}
}