package com.example.medicare.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "doctors")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Doctor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "specialty_id", nullable = false)
    private Specialty specialty;

    @Column(length = 100)
    private String degree;

    @Column(columnDefinition = "TEXT")
    private String description;
    @Column(name = "avatar_url", length = 500)
    private String avatarUrl;
    @Column(name = "practice_start_year")
    private Integer practiceStartYear;
    @Column(columnDefinition = "TEXT")
    private String education;
    @Column(name = "work_experience", columnDefinition = "TEXT")
    private String workExperience;
    @Column(columnDefinition = "TEXT")
    private String expertise;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;
}