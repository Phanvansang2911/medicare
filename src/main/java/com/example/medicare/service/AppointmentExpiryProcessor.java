package com.example.medicare.service;

import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.AppointmentStatusHistory;
import com.example.medicare.entity.DepositPayment;
import com.example.medicare.entity.DepositRefund;
import com.example.medicare.entity.Slot;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.DepositStatus;
import com.example.medicare.repository.AppointmentRepository;
import com.example.medicare.repository.AppointmentStatusHistoryRepository;
import com.example.medicare.repository.DepositPaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class AppointmentExpiryProcessor {
    private final AppointmentRepository appointments;
    private final AppointmentStatusHistoryRepository history;
    private final DepositPaymentRepository deposits;
    private final DepositHoldService holds;
    private final DepositPaymentService payments;
    private final AppointmentSlots slots;

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean expireIfOverdue(Long appointmentId) {
        Appointment appointment = appointments.findByIdForUpdate(appointmentId).orElse(null);
        if (appointment == null || (appointment.getStatus() != AppointmentStatus.PENDING
                && appointment.getStatus() != AppointmentStatus.PENDING_PAYMENT)) {
            return false;
        }

        if (appointment.getStatus() == AppointmentStatus.PENDING && (appointment.getExpiresAt() == null
                || appointment.getExpiresAt().isAfter(holds.now()))) {
            return false;
        }
        Slot slot = slots.lock(appointment.getSlot().getId());
        DepositPayment deposit = deposits.findByAppointmentIdForUpdate(appointmentId).orElse(null);
        Instant now = holds.now();
        if (appointment.getStatus() == AppointmentStatus.PENDING_PAYMENT) {
            return deposit != null && payments.expireHoldLocked(appointment, slot, deposit, now);
        }
        if (appointment.getExpiresAt().isAfter(now)) {
            return false;
        }

        appointment.setStatus(AppointmentStatus.EXPIRED);
        history.save(AppointmentStatusHistory.builder().appointment(appointment)
                .fromStatus(AppointmentStatus.PENDING).toStatus(AppointmentStatus.EXPIRED)
                .changedAt(now).note("Hết hạn xác nhận").build());
        slots.releaseLocked(slot, appointment.getId(), now);
        payments.requestRefundForApplied(deposit, DepositRefund.Reason.CONFIRMATION_EXPIRED, now);
        appointments.save(appointment);
        return true;
    }
}

@Component
@RequiredArgsConstructor
@Slf4j
class DepositExpiryScheduler {
    private final DepositPaymentRepository deposits;
    private final AppointmentExpiryProcessor processor;
    private final DepositHoldService holds;

    @Scheduled(fixedDelayString = "${medicare.deposit.expiry-poll-ms:15000}")
    public void expireHolds() {
        for (Long id : deposits.findExpiredAppointmentIds(DepositStatus.PENDING, holds.now(), PageRequest.of(0, 100))) {
            try {
                processor.expireIfOverdue(id);
            } catch (RuntimeException ex) {
                log.warn("Could not expire deposit hold for appointment {}", id, ex);
            }
        }
    }
}
