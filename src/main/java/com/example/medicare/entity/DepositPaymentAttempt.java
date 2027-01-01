package com.example.medicare.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "deposit_payment_attempts", uniqueConstraints = @UniqueConstraint(
        name = "uk_attempt_merchant_ref", columnNames = {"merchant_code", "txn_ref"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DepositPaymentAttempt {
    public enum Status { PENDING, SUCCEEDED, FAILED, EXPIRED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "deposit_payment_id", nullable = false)
    private DepositPayment deposit;

    @Column(nullable = false, length = 8)
    private String merchantCode;

    @Column(nullable = false, length = 100)
    private String txnRef;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(nullable = false)
    private Instant gatewayCreatedAt;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant nextReconcileAt;

    @Column(length = 45)
    private String checkoutIp;

    @Column(nullable = false, columnDefinition = "BIT")
    private boolean manualReconcile;
}
