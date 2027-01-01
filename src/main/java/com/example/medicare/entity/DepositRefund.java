package com.example.medicare.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "deposit_refunds", uniqueConstraints = @UniqueConstraint(
        name = "uk_refund_gateway_txn", columnNames = {"gateway_merchant_code", "gateway_refund_no"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DepositRefund {
    public enum Status { REQUESTED, PROCESSING, RECONCILING, REFUNDED, FAILED }
    public enum Reason {
        PATIENT_CANCELLED, DOCTOR_REJECTED, CONFIRMATION_EXPIRED, LATE_PAYMENT, AMOUNT_MISMATCH, EXTRA_PAYMENT
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "receipt_id", nullable = false, unique = true)
    private DepositReceipt receipt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Reason reasonCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(length = 32)
    private String currentRequestId;

    @Column(length = 15)
    private String gatewayRefundNo;

    @Column(length = 8)
    private String gatewayMerchantCode;

    private Instant nextActionAt;

    @Column(length = 36)
    private String claimToken;

    private Instant lockedUntil;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant refundedAt;
}
