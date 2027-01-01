package com.example.medicare.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "deposit_receipts", uniqueConstraints = @UniqueConstraint(
        name = "uk_receipt_gateway_txn", columnNames = {"merchant_code", "gateway_transaction_no"}))
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DepositReceipt {
    public enum Disposition { APPLIED, LATE, AMOUNT_MISMATCH, EXTRA_PAYMENT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "attempt_id", nullable = false, foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private DepositPaymentAttempt attempt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "deposit_payment_id", nullable = false, foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private DepositPayment deposit;

    @Column(nullable = false, length = 8)
    private String merchantCode;

    @Column(nullable = false, length = 15)
    private String gatewayTransactionNo;

    @Column(nullable = false)
    private long amountVnd;

    private Instant gatewayPaidAt;

    @Column(nullable = false)
    private Instant verifiedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Disposition disposition;
}
