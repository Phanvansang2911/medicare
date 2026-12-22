package com.example.medicare.entity;
import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;
@Entity
@Table(name = "password_reset_otp")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PasswordResetOtp {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            nullable = false,
            unique = true
    )
    private User user;
    @Column(name = "otp_hash", nullable = false, length = 255)
    private String otpHash;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Builder.Default
    @Column(nullable = false)
    private int attempts = 0;
    @Builder.Default
    @Column(nullable = false)
    private boolean used = false;
    @Column(name = "reset_token_hash", length = 255)
    private String resetTokenHash;
    @Column(name = "reset_token_expires_at")
    private Instant resetTokenExpiresAt;
    @Builder.Default
    @Column(name = "reset_token_used", nullable = false)
    private boolean resetTokenUsed = false;
    @Builder.Default
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
