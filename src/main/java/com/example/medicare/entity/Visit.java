package com.example.medicare.entity;

import com.example.medicare.enums.VisitStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** One clinical visit per appointment. */
@Entity
@Table(name = "visits", uniqueConstraints =
        @UniqueConstraint(name = "uk_visit_appointment", columnNames = "appointment_id"))
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Visit {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "appointment_id", nullable = false)
    private Appointment appointment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id", nullable = false)
    private Doctor doctor;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "checked_in_by", nullable = false)
    private User checkedInBy;

    @Column(name = "checked_in_at", nullable = false)
    private Instant checkedInAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private VisitStatus status = VisitStatus.WAITING;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "doctor_note", columnDefinition = "TEXT")
    private String doctorNote;

    @Version
    private Long version;
}
