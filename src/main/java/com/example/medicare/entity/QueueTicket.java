package com.example.medicare.entity;

import com.example.medicare.enums.QueueTicketStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;

/** Unique position in a doctor's daily queue. */
@Entity
@Table(name = "queue_tickets", uniqueConstraints = {
        @UniqueConstraint(name = "uk_queue_ticket_visit", columnNames = "visit_id"),
        @UniqueConstraint(name = "uk_queue_ticket_doctor_day_number",
                columnNames = {"doctor_id", "queue_date", "queue_number"})
}, indexes = @Index(name = "idx_queue_ticket_doctor_day", columnList = "doctor_id,queue_date,status"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class QueueTicket {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "visit_id", nullable = false)
    private Visit visit;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id", nullable = false)
    private Doctor doctor;

    @Column(name = "queue_date", nullable = false)
    private LocalDate queueDate;

    @Column(name = "queue_number", nullable = false)
    private Integer queueNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    @Builder.Default
    private QueueTicketStatus status = QueueTicketStatus.WAITING;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Version
    private Long version;
}
