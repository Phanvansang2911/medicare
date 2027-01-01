package com.example.medicare.dto;

import com.example.medicare.entity.DepositPaymentAttempt;
import com.example.medicare.entity.DepositRefund;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.DepositStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public record DepositDetailsResponse(Long appointmentId, AppointmentStatus appointmentStatus,
                                     DepositStatus depositStatus, long amountVnd, String currency,
                                     Instant holdExpiresAt, Instant confirmBy, Instant paidAt,
                                     DepositPaymentAttempt.Status attemptStatus,
                                     List<RefundSummary> refunds, Actions actions, Instant serverTime,
                                     String doctorName, LocalDate slotDate, LocalTime startTime, LocalTime endTime) {
    public record RefundSummary(Long id, long amountVnd, DepositRefund.Status status,
                                Instant requestedAt, Instant refundedAt) {}

    public record Actions(boolean cancel, boolean reschedule) {}
}
