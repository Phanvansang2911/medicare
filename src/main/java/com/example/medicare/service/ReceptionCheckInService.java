package com.example.medicare.service;

import com.example.medicare.config.BookingProperties;
import com.example.medicare.dto.ReceptionCheckInResponse;
import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.AppointmentStatusHistory;
import com.example.medicare.entity.User;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.Role;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.AppointmentRepository;
import com.example.medicare.repository.AppointmentStatusHistoryRepository;
import com.example.medicare.security.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class ReceptionCheckInService {
    private final AppointmentRepository appointmentRepository;
    private final AppointmentStatusHistoryRepository historyRepository;
    private final CurrentUserService currentUserService;
    private final ClinicalRegistrationService registrationService;
    private final BookingProperties properties;

    @Transactional
    public ReceptionCheckInResponse checkIn(Long appointmentId) {
        User receptionist = currentUserService.getCurrentUser();
        if (receptionist.getRole() != Role.RECEPTIONIST) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "Receptionist permission required");
        }
        if (appointmentId == null || appointmentId < 1) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "Invalid appointment id");
        }
        // PESSIMISTIC_WRITE protects status, visit, history and queue creation against retries.
        Appointment appointment = appointmentRepository.findByIdForUpdate(appointmentId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Appointment not found"));
        if (appointment.getStatus() != AppointmentStatus.CONFIRMED) {
            throw new BusinessException(HttpStatus.CONFLICT, "Only confirmed appointments may check in");
        }
        if (!appointment.getSlot().getSlotDate().equals(LocalDate.now())) {
            throw new BusinessException(HttpStatus.CONFLICT, "Check-in is allowed only on the appointment date");
        }
        LocalDateTime slotStart = LocalDateTime.of(appointment.getSlot().getSlotDate(),
                appointment.getSlot().getStartTime());
        if (LocalDateTime.now().isBefore(slotStart.minusMinutes(properties.getCheckinMinutesBefore()))) {
            throw new BusinessException(HttpStatus.CONFLICT, "Check-in window has not opened");
        }
        appointment.setStatus(AppointmentStatus.ARRIVED);
        appointment.setArrivedAt(Instant.now());
        appointmentRepository.save(appointment);
        historyRepository.save(AppointmentStatusHistory.builder()
                .appointment(appointment)
                .fromStatus(AppointmentStatus.CONFIRMED)
                .toStatus(AppointmentStatus.ARRIVED)
                .changedBy(receptionist)
                .note("Receptionist check-in")
                .build());
        ClinicalRegistrationService.Registration registration =
                registrationService.createForArrivedAppointment(appointment, receptionist);
        return ReceptionCheckInResponse.of(appointment.getId(), registration);
    }
}
