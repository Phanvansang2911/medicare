package com.example.medicare.security;
import com.example.medicare.entity.User;
import com.example.medicare.enums.Role;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
class JwtServiceVersionTest {
    // Test-only secret. Never use this in production.
    private static final String SECRET =
            "medicare-unit-test-only-secret-0123456789";
    private final JwtService jwtService =
            new JwtService(SECRET, 60);
    private User user(long version) {
        return User.builder()
                .id(1L)
                .email("patient@example.com")
                .role(Role.PATIENT)
                .tokenVersion(version)
                .build();
    }
    @Test
    void versionZeroCanBeReadFromRealJwt() {
        String token = jwtService.generateToken(user(0L));
        assertEquals(
                Optional.of(0L),
                jwtService.extractTokenVersion(token)
        );
        assertEquals(
                Optional.of("patient@example.com"),
                jwtService.validateAndGetEmail(token)
        );
    }
    @Test
    void newVersionCanBeReadFromRealJwt() {
        String token = jwtService.generateToken(user(1L));
        assertEquals(
                Optional.of(1L),
                jwtService.extractTokenVersion(token)
        );
    }
    @Test
    void invalidJwtIsRejected() {
        assertTrue(
                jwtService.extractTokenVersion(
                        "invalid-token"
                ).isEmpty()
        );
    }
    @Test
    void legacyJwtDefaultsToVersionZero() {
        String token = Jwts.builder()
                .subject("patient@example.com")
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(
                        Instant.now().plusSeconds(600)
                ))
                .signWith(Keys.hmacShaKeyFor(
                        SECRET.getBytes(StandardCharsets.UTF_8)
                ))
                .compact();
        assertEquals(
                Optional.of(0L),
                jwtService.extractTokenVersion(token)
        );
    }
}