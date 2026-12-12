package com.example.medicare.repository;

import com.example.medicare.entity.Visit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface VisitRepository extends JpaRepository<Visit, Long> {
    Optional<Visit> findByAppointmentId(Long appointmentId);
    long countByAppointmentId(Long appointmentId);
}
