package com.example.medicare.security;
import com.example.medicare.exception.BusinessException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.util.ReflectionTestUtils;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import static org.junit.jupiter.api.Assertions.*;
class GoogleTokenVerifierTest {
    private static final String CLIENT_ID =
            "test-client.apps.googleusercontent.com";
    private static final String NONCE = "N".repeat(43);
    private static KeyPair trustedKey;
    private static KeyPair untrustedKey;
    private GoogleTokenVerifier verifier;
    @BeforeAll
    static void generateKeys() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        trustedKey = generator.generateKeyPair();
        untrustedKey = generator.generateKeyPair();
    }
    @BeforeEach
    void setUp() {
        verifier = new GoogleTokenVerifier(CLIENT_ID);
        var decoder = NimbusJwtDecoder
                .withPublicKey(
                        (RSAPublicKey) trustedKey.getPublic()
                )
                .build();
        ReflectionTestUtils.setField(
                verifier,
                "decoder",
                decoder
        );
    }
    private JWTClaimsSet.Builder claims() {
        Instant now = Instant.now();
        return new JWTClaimsSet.Builder()
                .issuer("https://accounts.google.com")
                .audience(CLIENT_ID)
                .subject("google-test-subject")
                .issueTime(Date.from(now.minusSeconds(5)))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .claim("email", "patient@example.com")
                .claim("email_verified", true)
                .claim("name", "Test Patient")
                .claim("nonce", NONCE);
    }
    private String sign(
            JWTClaimsSet.Builder builder,
            KeyPair key
    ) throws Exception {
        SignedJWT token = new SignedJWT(
                new JWSHeader(JWSAlgorithm.RS256),
                builder.build()
        );
        token.sign(new RSASSASigner(key.getPrivate()));
        return token.serialize();
    }
    private String token(JWTClaimsSet.Builder builder)
            throws Exception {
        return sign(builder, trustedKey);
    }
    @Test
    void validSignedTokenIsAccepted() throws Exception {
        var identity = verifier.verify(token(claims()));
        assertEquals("google-test-subject", identity.subject());
        assertEquals("patient@example.com", identity.email());
        assertEquals("Test Patient", identity.fullName());
        assertEquals(NONCE, identity.nonce());
    }
    @Test
    void wrongSignatureIsRejected() throws Exception {
        String value = sign(claims(), untrustedKey);
        assertThrows(BusinessException.class,
                () -> verifier.verify(value));
    }
    @Test
    void wrongAudienceIsRejected() throws Exception {
        String value = token(
                claims().audience("another-client")
        );
        assertThrows(BusinessException.class,
                () -> verifier.verify(value));
    }
    @Test
    void wrongIssuerIsRejected() throws Exception {
        String value = token(
                claims().issuer("https://example.com")
        );
        assertThrows(BusinessException.class,
                () -> verifier.verify(value));
    }
    @Test
    void expiredTokenIsRejected() throws Exception {
        String value = token(
                claims().expirationTime(
                        Date.from(
                                Instant.now().minusSeconds(120)
                        )
                )
        );
        assertThrows(BusinessException.class,
                () -> verifier.verify(value));
    }
    @Test
    void futureIssuedTokenIsRejected() throws Exception {
        String value = token(
                claims().issueTime(
                        Date.from(
                                Instant.now().plusSeconds(120)
                        )
                )
        );
        assertThrows(BusinessException.class,
                () -> verifier.verify(value));
    }
    @Test
    void unverifiedEmailIsRejected() throws Exception {
        String value = token(
                claims().claim("email_verified", false)
        );
        assertThrows(BusinessException.class,
                () -> verifier.verify(value));
    }
    @Test
    void missingSubjectIsRejected() throws Exception {
        String value = token(claims().subject(null));
        assertThrows(BusinessException.class,
                () -> verifier.verify(value));
    }
    @Test
    void missingEmailIsRejected() throws Exception {
        String value = token(
                claims().claim("email", null)
        );
        assertThrows(BusinessException.class,
                () -> verifier.verify(value));
    }
    @Test
    void missingNonceIsRejected() throws Exception {
        String value = token(
                claims().claim("nonce", null)
        );
        assertThrows(BusinessException.class,
                () -> verifier.verify(value));
    }
    @Test
    void malformedNonceIsRejected() throws Exception {
        String value = token(
                claims().claim("nonce", "invalid")
        );
        assertThrows(BusinessException.class,
                () -> verifier.verify(value));
    }
    @Test
    void malformedJwtIsRejected() {
        assertThrows(BusinessException.class,
                () -> verifier.verify("not-a-jwt"));
    }
    @Test
    void blankTokenIsRejected() {
        assertThrows(BusinessException.class,
                () -> verifier.verify(""));
    }
    @Test
    void unconfiguredClientIsRejected() {
        var disabled = new GoogleTokenVerifier("");
        assertThrows(BusinessException.class,
                () -> disabled.verify("test"));
    }
    @Test
    void wrongAuthorizedPartyIsRejected() throws Exception {
        String value = token(
                claims().claim("azp", "another-client")
        );
        assertThrows(BusinessException.class,
                () -> verifier.verify(value));
    }
    @Test
    void emailIsNormalized() throws Exception {
        var identity = verifier.verify(
                token(claims().claim(
                        "email",
                        "Patient@EXAMPLE.COM"
                ))
        );
        assertEquals(
                "patient@example.com",
                identity.email()
        );
    }
}