package com.example.medicare.security;
import com.example.medicare.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.Locale;
import java.util.List;
@Service
public class GoogleTokenVerifier {
    private final String clientId;
    private final NimbusJwtDecoder decoder;
    public GoogleTokenVerifier(
            @Value("${GOOGLE_CLIENT_ID:}") String clientId) {
        this.clientId = clientId.trim();
        this.decoder = NimbusJwtDecoder
                .withJwkSetUri(
                    "https://www.googleapis.com/oauth2/v3/certs"
                )
                .build();
    }
    public GoogleIdentity verify(String idToken) {
        if (clientId.isBlank()) {
            throw new BusinessException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Google Login is not configured"
            );
        }
        if (idToken == null || idToken.isBlank()
                || idToken.length() > 10000) {
            throw invalidToken();
        }
        try {
            Jwt jwt = decoder.decode(idToken);
            String issuer = jwt.getClaimAsString("iss");
            if (!"accounts.google.com".equals(issuer)
                    && !"https://accounts.google.com".equals(issuer)) {
                throw invalidToken();
            }
            List<String> audience = jwt.getAudience();
            if (audience == null || !audience.contains(clientId)) {
                throw invalidToken();
            }
            String azp = jwt.getClaimAsString("azp");
            if ((audience.size() > 1 && azp == null)
                    || (azp != null && !clientId.equals(azp))) {
                throw invalidToken();
            }
            Instant now = Instant.now();
            if (jwt.getExpiresAt() == null
                    || !jwt.getExpiresAt().isAfter(now)) {
                throw invalidToken();
            }
            if (jwt.getIssuedAt() == null
                    || jwt.getIssuedAt().isAfter(now.plusSeconds(60))) {
                throw invalidToken();
            }
            if (!Boolean.TRUE.equals(
                    jwt.getClaims().get("email_verified"))) {
                throw invalidToken();
            }
            String subject = jwt.getSubject();
            String email = jwt.getClaimAsString("email");
            String name = jwt.getClaimAsString("name");
            if (subject == null || subject.isBlank()
                    || subject.length() > 255
                    || email == null || email.isBlank()
                    || email.length() > 255) {
                throw invalidToken();
            }
            email = email.trim().toLowerCase(Locale.ROOT);
            if (name == null || name.isBlank()) {
                name = email.split("@", 2)[0];
            }
            name = name.trim();
            if (name.length() > 150) {
                name = name.substring(0, 150);
            }
            String nonce = jwt.getClaimAsString("nonce");
            if (nonce == null || nonce.length() != 43) {
                throw invalidToken();
            }
            return new GoogleIdentity(subject, email, name, nonce);
        } catch (JwtException | IllegalArgumentException ex) {
            throw invalidToken();
        }
    }
    private BusinessException invalidToken() {
        return new BusinessException(
                HttpStatus.UNAUTHORIZED,
                "Invalid Google ID token"
        );
    }
    public record GoogleIdentity(
            String subject,
            String email,
            String fullName,
            String nonce
    ) {}
}