package com.example.medicare.service;

import com.example.medicare.config.BookingProperties;
import com.example.medicare.config.DepositProperties;
import com.example.medicare.dto.DepositQuoteResponse;
import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.DepositPayment;
import com.example.medicare.entity.DepositPaymentEvent;
import com.example.medicare.entity.DepositPolicySnapshot;
import com.example.medicare.entity.Slot;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.DepositStatus;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.DepositPaymentEventRepository;
import com.example.medicare.repository.DepositPaymentRepository;
import com.example.medicare.repository.SlotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class DepositHoldService {
    static final String PROVIDER = "VNPAY";
    static final ZoneId CLINIC_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final DepositPaymentRepository depositRepo;
    private final DepositPaymentEventRepository events;
    private final SlotRepository slots;
    private final DepositProperties props;
    private final BookingProperties booking;
    private final Clock clock;

    Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    static Instant slotStart(Slot slot) {
        return slot.getSlotDate().atTime(slot.getStartTime()).atZone(CLINIC_ZONE).toInstant();
    }

    DepositPolicySnapshot policyFor(DepositPayment payment) {
        return payment.getPolicySnapshot() != null ? payment.getPolicySnapshot() : props.snapshot(booking);
    }

    @Transactional(readOnly = true)
    public DepositQuoteResponse quote(Long slotId) {
        if (slotId == null || slotId <= 0) {
            throw new BusinessException("Khung giờ không hợp lệ");
        }
        Slot slot = slots.findById(slotId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy khung giờ"));
        Instant now = now();
        DepositPolicySnapshot policy = props.snapshot(booking);
        boolean enabled = props.isEnabled();
        long amount = props.getAmount();
        validateSlot(slot, now, enabled ? policy.bookingLeadMinutes() : booking.getMinAdvanceHours() * 60L);
        if (!enabled) {
            return new DepositQuoteResponse(slotId, false, null, null, null, null, null,
                    slotId + ".off", now);
        }
        return new DepositQuoteResponse(slotId, true, amount, "VND", policy.holdMinutes() * 60L,
                policy.bookingLeadMinutes() * 60L, policy.version(), quoteVersion(slotId, policy, amount), now);
    }

    HoldTerms checkQuote(Slot slot, String supplied, Instant now) {
        if (!props.isEnabled()) {
            if (supplied != null && !supplied.equals(slot.getId() + ".off")) {
                throw new BusinessException(HttpStatus.CONFLICT, "QUOTE_CHANGED", "Báo giá đã thay đổi");
            }
            return null;
        }
        DepositPolicySnapshot policy = props.snapshot(booking);
        long amount = props.getAmount();
        validateSlot(slot, now, policy.bookingLeadMinutes());
        if (supplied == null || supplied.isBlank()) {
            throw new BusinessException(HttpStatus.CONFLICT, "QUOTE_REQUIRED", "Vui lòng lấy báo giá đặt cọc");
        }
        if (!quoteVersion(slot.getId(), policy, amount).equals(supplied)) {
            throw new BusinessException(HttpStatus.CONFLICT, "QUOTE_CHANGED", "Báo giá đã thay đổi");
        }
        return new HoldTerms(policy, amount);
    }

    private void validateSlot(Slot slot, Instant now, long leadMinutes) {
        if (!slot.getDoctor().isActive() || slot.getStatus() != SlotStatus.AVAILABLE
                || !slot.getStartTime().isBefore(slot.getEndTime())) {
            throw new BusinessException(HttpStatus.CONFLICT, "SLOT_ALREADY_BOOKED", "Khung giờ không khả dụng");
        }
        requireLead(slot, now, leadMinutes);
        if (slot.getSlotDate().isAfter(LocalDate.ofInstant(now, CLINIC_ZONE).plusDays(booking.getMaxAdvanceDays()))) {
            throw new BusinessException("Khung giờ vượt giới hạn đặt trước");
        }
    }

    static void requireLead(Slot slot, Instant now, long leadMinutes) {
        if (slotStart(slot).isBefore(now.plus(leadMinutes, ChronoUnit.MINUTES))) {
            throw new BusinessException(HttpStatus.CONFLICT, "BOOKING_TOO_LATE", "Khung giờ quá sát giờ khám");
        }
    }

    private String quoteVersion(Long slotId, DepositPolicySnapshot policy, long amount) {
        return slotId + "." + amount + "." + policy.version() + "." + policy.holdMinutes()
                + "." + policy.confirmationCutoffMinutes() + "." + policy.minimumDoctorMinutes()
                + "." + policy.confirmationTimeoutHours() + "." + policy.cancelMinHours()
                + "." + policy.legacyMinAdvanceHours();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    DepositPayment createForAppointment(Appointment appointment, HoldTerms terms) {
        Objects.requireNonNull(appointment, "Appointment is required");
        if (appointment.getId() == null || appointment.getId() <= 0) {
            throw new IllegalArgumentException("Appointment must be persisted first");
        }
        if (appointment.getStatus() != AppointmentStatus.PENDING_PAYMENT || appointment.getExpiresAt() != null) {
            throw new IllegalStateException("Appointment must be awaiting payment without a confirmation deadline");
        }
        Instant bookedAt = Objects.requireNonNull(appointment.getBookedAt());
        Instant expiresAt = bookedAt.plus(terms.policy().holdMinutes(), ChronoUnit.MINUTES);
        if (!expiresAt.isAfter(now())) {
            throw new IllegalStateException("Invalid payment hold expiry");
        }
        if (depositRepo.findByAppointmentId(appointment.getId()).isPresent()) {
            throw new IllegalStateException("Deposit already exists");
        }
        DepositPayment payment = depositRepo.save(DepositPayment.builder()
                .appointment(appointment)
                .amount(terms.amountVnd())
                .currency("VND")
                .provider(PROVIDER)
                .policySnapshot(terms.policy())
                .status(DepositStatus.PENDING)
                .createdAt(bookedAt)
                .expiresAt(expiresAt)
                .build());
        events.save(DepositPaymentEvent.builder().deposit(payment).eventKey("hold-created")
                .eventType(DepositPaymentEvent.Type.HOLD_CREATED).recordedAt(bookedAt).build());
        return payment;
    }

    record HoldTerms(DepositPolicySnapshot policy, long amountVnd) {}
}
