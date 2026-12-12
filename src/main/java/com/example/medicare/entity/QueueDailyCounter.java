package com.example.medicare.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

/** Hibernate's test-schema mapping for the JDBC-locked queue counter table. */
@Entity
@Table(name = "queue_daily_counters", uniqueConstraints =
        @UniqueConstraint(name = "uk_queue_daily_doctor_date", columnNames = {"doctor_id", "queue_date"}))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class QueueDailyCounter {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id", nullable = false)
    private Doctor doctor;

    @Column(name = "queue_date", nullable = false)
    private LocalDate queueDate;

    @Column(name = "last_number", nullable = false)
    @Builder.Default
    private Integer lastNumber = 0;
}
