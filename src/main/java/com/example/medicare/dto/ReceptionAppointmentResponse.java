package com.example.medicare.dto;

import com.example.medicare.entity.Appointment;
import com.example.medicare.enums.AppointmentStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/** Minimal reception-facing DTO. Never return medical notes, diagnoses or JPA entities. */
public record ReceptionAppointmentResponse(
        Long appointmentId,
        Long patientId,
        String patientName,
        String patientPhone,
        Long doctorId,
        String doctorName,
        LocalDate date,
        LocalTime startTime,
        LocalTime endTime,
        AppointmentStatus status,
        Instant bookedAt
) {
    public static ReceptionAppointmentResponse from(Appointment appointment) {
        return new ReceptionAppointmentResponse(
                appointment.getId(),
                appointment.getPatient().getId(),
                appointment.getPatient().getUser().getFullName(),
                appointment.getPatient().getUser().getPhone(),
                appointment.getDoctor().getId(),
                appointment.getDoctor().getUser().getFullName(),
                appointment.getSlot().getSlotDate(),
                appointment.getSlot().getStartTime(),
                appointment.getSlot().getEndTime(),
                appointment.getStatus(),
                appointment.getBookedAt()
        );
    }
}
