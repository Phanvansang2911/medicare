package com.example.medicare.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "deposit_payment_events", uniqueConstraints = @UniqueConstraint(
        name = "uk_deposit_payment_event", columnNames = {"deposit_payment_id", "event_key"}))
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DepositPaymentEvent {
    public enum Type {
        HOLD_CREATED, HOLD_CANCELLED, HOLD_EXPIRED, ATTEMPT_CREATED,
        RECEIPT_VERIFIED, REFUND_REQUESTED, LEGACY_REVIEW_REQUIRED,
        PAYMENT_FAILED, REFUND_SENT, REFUND_RECONCILING, REFUND_COMPLETED, REFUND_FAILED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "deposit_payment_id", nullable = false)
    private DepositPayment deposit;

    @Column(nullable = false, length = 191)
    private String eventKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Type eventType;

    @Column(nullable = false)
    private Instant recordedAt;
}
