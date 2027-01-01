package com.example.medicare.entity;
import com.example.medicare.enums.DepositStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
@Entity
@Table(
    name = "deposit_payments",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_deposit_appointment",
            columnNames = "appointment_id"
        ),
        @UniqueConstraint(
            name = "uk_deposit_order_code",
            columnNames = "order_code"
        )
    },
    indexes = {
        @Index(
            name = "idx_deposit_status_expiry",
            columnList = "status,expires_at"
        )
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DepositPayment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "appointment_id", nullable = false)
    private Appointment appointment;
    @Column(name = "order_code")
    private Long orderCode;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "policy_snapshot")
    private DepositPolicySnapshot policySnapshot;
    @Column(nullable = false)
    private Long amount;
    @Builder.Default
    @Column(nullable = false, length = 3)
    private String currency = "VND";
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private DepositStatus status = DepositStatus.PENDING;
    @Column(nullable = false, length = 20)
    private String provider;
    @Column(name = "payment_link_id", length = 100)
    private String paymentLinkId;
    @Column(name = "transaction_reference", length = 150)
    private String transactionReference;
    @Column(name = "received_amount")
    private Long receivedAmount;
    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Column(name = "paid_at")
    private Instant paidAt;
    @Column(name = "refunded_at")
    private Instant refundedAt;
    @Column(name = "review_reason", length = 255)
    private String reviewReason;
    @Version
    @Column(nullable = false)
    private Long version;
}
