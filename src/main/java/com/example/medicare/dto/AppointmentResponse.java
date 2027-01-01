package com.example.medicare.dto;

import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.DepositPayment;
import com.example.medicare.enums.DepositStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

public record AppointmentResponse(
        Long id,
        Long slotId,
        Long doctorId,
        String doctorName,
        String specialtyName,
        Long patientId,
        String patientName,
        String patientPhone,
        LocalDate slotDate,
        LocalTime startTime,
        LocalTime endTime,
        String status,
        String reason,
        String doctorNote,
        String rejectReason,
        String cancelReason,
        Instant bookedAt,
        Instant confirmedAt,
        Instant arrivedAt,
        Instant completedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) DepositSummary deposit,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant serverTime,
        @JsonInclude(JsonInclude.Include.NON_NULL) Long depositId
) {
    public static AppointmentResponse from(Appointment a) {
        return from(a, null, null);
    }

    public static AppointmentResponse from(Appointment a, DepositPayment payment, Instant now) {
        return from(a, payment, now, null);
    }

    public static AppointmentResponse forAdmin(Appointment appointment, Long depositId) {
        return from(appointment, null, null, depositId);
    }

    private static AppointmentResponse from(Appointment a, DepositPayment payment, Instant now, Long depositId) {
        return new AppointmentResponse(
                a.getId(),
                a.getSlot().getId(),
                a.getDoctor().getId(),
                a.getDoctor().getUser().getFullName(),
                a.getDoctor().getSpecialty().getName(),
                a.getPatient().getId(),
                a.getPatient().getUser().getFullName(),
                a.getPatient().getUser().getPhone(),
                a.getSlot().getSlotDate(),
                a.getSlot().getStartTime(),
                a.getSlot().getEndTime(),
                a.getStatus().name(),
                a.getReason(),
                a.getDoctorNote(),
                a.getRejectReason(),
                a.getCancelReason(),
                a.getBookedAt(),
                a.getConfirmedAt(),
                a.getArrivedAt(),
                a.getCompletedAt(),
                payment == null ? null : new DepositSummary(payment.getStatus(), payment.getAmount(),
                        payment.getCurrency(), payment.getExpiresAt(), payment.getPaidAt()),
                payment == null ? null : now,
                depositId
        );
    }

    public record DepositSummary(DepositStatus status, long amountVnd, String currency,
                                 Instant holdExpiresAt, Instant paidAt) {}
}
