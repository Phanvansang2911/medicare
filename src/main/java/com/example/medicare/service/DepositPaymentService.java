package com.example.medicare.service;

import com.example.medicare.entity.*;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.DepositStatus;
import com.example.medicare.enums.NotificationType;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DepositPaymentService {
    private final AppointmentRepository appointments;
    private final AppointmentStatusHistoryRepository history;
    private final DepositPaymentRepository deposits;
    private final DepositPaymentAttemptRepository attempts;
    private final DepositReceiptRepository receipts;
    private final DepositRefundRepository refunds;
    private final DepositPaymentEventRepository events;
    private final AppointmentSlots slots;
    private final DepositHoldService holds;
    private final NotificationService notifications;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    DepositPaymentAttempt openAttempt(Long appointmentId, String merchantCode) {
        return openAttempt(appointmentId, merchantCode, null, null, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    VnpaySandboxGateway.PaymentOrder openCheckout(Long appointmentId, Long patientId, String merchantCode,
                                                  String ip, Duration reconcileDelay) {
        DepositPaymentAttempt attempt = openAttempt(appointmentId, merchantCode, patientId, ip, reconcileDelay);
        return new VnpaySandboxGateway.PaymentOrder(attempt.getMerchantCode(), attempt.getTxnRef(),
                attempt.getDeposit().getAmount(), attempt.getCheckoutIp(), attempt.getGatewayCreatedAt(),
                attempt.getExpiresAt());
    }

    private DepositPaymentAttempt openAttempt(Long appointmentId, String merchantCode, Long patientId,
                                                String ip, Duration reconcileDelay) {
        if (merchantCode == null || !merchantCode.matches("[A-Za-z0-9]{8}")) {
            throw new IllegalArgumentException("Invalid sandbox merchant");
        }
        Appointment appointment = lockAppointment(appointmentId);
        if (patientId != null && !appointment.getPatient().getId().equals(patientId)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy lịch");
        }
        Slot slot = slots.lock(appointment.getSlot().getId());
        DepositPayment deposit = lockDeposit(appointmentId);
        Instant now = holds.now();
        if (ip != null && !deposit.getExpiresAt().truncatedTo(ChronoUnit.SECONDS).isAfter(now)) {
            throw new BusinessException(HttpStatus.CONFLICT, "HOLD_EXPIRED", "Đã hết thời hạn thanh toán");
        }
        if (!eligible(appointment, slot, deposit, now)) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVALID_APPOINTMENT_STATE", "Lịch không còn chờ thanh toán");
        }
        DepositPaymentAttempt pending = attempts.findFirstByDepositIdAndStatusOrderByIdDesc(
                deposit.getId(), DepositPaymentAttempt.Status.PENDING).orElse(null);
        if (pending != null) {
            if (!merchantCode.equals(pending.getMerchantCode())) {
                throw new BusinessException(HttpStatus.CONFLICT, "MERCHANT_MISMATCH",
                        "Lượt thanh toán thuộc cấu hình Sandbox khác");
            }
            if (ip != null && pending.getCheckoutIp() == null) {
                pending.setCheckoutIp(ip);
                pending.setNextReconcileAt(now.plus(reconcileDelay));
            }
            return pending;
        }
        DepositPaymentAttempt attempt = attempts.save(DepositPaymentAttempt.builder()
                .deposit(deposit).merchantCode(merchantCode)
                .txnRef(UUID.randomUUID().toString().replace("-", ""))
                .status(DepositPaymentAttempt.Status.PENDING).gatewayCreatedAt(now)
                .expiresAt(deposit.getExpiresAt()).checkoutIp(ip)
                .nextReconcileAt(ip == null ? null : now.plus(reconcileDelay)).build());
        event(deposit, "attempt:" + attempt.getId(), DepositPaymentEvent.Type.ATTEMPT_CREATED, now);
        return attempt;
    }

    // The gateway adapter will call this only after verifying provider evidence. No controller calls this.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    DepositReceipt recordVerifiedReceipt(VerifiedReceipt proof) {
        return ingestVerifiedReceipt(proof).receipt();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    ReceiptHandling handleVerifiedReceipt(VerifiedReceipt proof) {
        return ingestVerifiedReceipt(proof);
    }

    private ReceiptHandling ingestVerifiedReceipt(VerifiedReceipt proof) {
        Objects.requireNonNull(proof, "Verified receipt required");
        Long appointmentId = attempts.findAppointmentId(proof.merchantCode(), proof.txnRef())
                .orElseThrow(() -> new IllegalArgumentException("Unknown sandbox payment attempt"));
        Appointment appointment = lockAppointment(appointmentId);
        Slot slot = slots.lock(appointment.getSlot().getId());
        DepositPayment deposit = lockDeposit(appointmentId);
        DepositPaymentAttempt attempt = attempts.findByMerchantCodeAndTxnRef(proof.merchantCode(), proof.txnRef())
                .orElseThrow(() -> new IllegalStateException("Attempt disappeared"));
        if (!DepositHoldService.PROVIDER.equals(deposit.getProvider())
                || !deposit.getId().equals(attempt.getDeposit().getId())) {
            throw new IllegalStateException("Attempt does not belong to a VNPAY deposit");
        }

        DepositReceipt existing = receipts.findByMerchantCodeAndGatewayTransactionNo(
                proof.merchantCode(), proof.gatewayTransactionNo()).orElse(null);
        if (existing != null) {
            if (!existing.getAttempt().getId().equals(attempt.getId()) || existing.getAmountVnd() != proof.amountVnd()) {
                throw new IllegalArgumentException("Conflicting verified transaction");
            }
            return new ReceiptHandling(existing, true);
        }

        Instant now = holds.now();
        expireHoldLocked(appointment, slot, deposit, now);
        DepositReceipt.Disposition disposition = classify(proof, appointment, slot, deposit, now);
        DepositReceipt receipt = receipts.save(DepositReceipt.builder()
                .attempt(attempt).deposit(deposit).merchantCode(proof.merchantCode())
                .gatewayTransactionNo(proof.gatewayTransactionNo()).amountVnd(proof.amountVnd())
                .gatewayPaidAt(proof.gatewayPaidAt()).verifiedAt(now).disposition(disposition).build());
        attempt.setStatus(DepositPaymentAttempt.Status.SUCCEEDED);
        attempt.setNextReconcileAt(null);
        event(deposit, "receipt:" + receipt.getId(), DepositPaymentEvent.Type.RECEIPT_VERIFIED, now);

        switch (disposition) {
            case APPLIED -> applyDeposit(appointment, slot, deposit, receipt, now);
            case LATE -> requestRefund(receipt, DepositRefund.Reason.LATE_PAYMENT, now);
            case AMOUNT_MISMATCH -> requestRefund(receipt, DepositRefund.Reason.AMOUNT_MISMATCH, now);
            case EXTRA_PAYMENT -> requestRefund(receipt, DepositRefund.Reason.EXTRA_PAYMENT, now);
        }
        return new ReceiptHandling(receipt, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    boolean noteGatewayFailure(String merchant, String reference, Instant nextLookup) {
        Long appointmentId = attempts.findAppointmentId(merchant, reference)
                .orElseThrow(() -> new IllegalArgumentException("Unknown sandbox payment attempt"));
        lockAppointment(appointmentId);
        DepositPayment deposit = lockDeposit(appointmentId);
        DepositPaymentAttempt attempt = attempts.findByMerchantCodeAndTxnRef(merchant, reference)
                .orElseThrow(() -> new IllegalStateException("Attempt disappeared"));
        if (!DepositHoldService.PROVIDER.equals(deposit.getProvider()) || !attempt.getDeposit().getId().equals(deposit.getId())
                || attempt.getStatus() != DepositPaymentAttempt.Status.PENDING) {
            return false;
        }
        attempt.setStatus(DepositPaymentAttempt.Status.FAILED);
        attempt.setNextReconcileAt(nextLookup);
        event(deposit, "attempt-failed:" + attempt.getId(), DepositPaymentEvent.Type.PAYMENT_FAILED, holds.now());
        return true;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    boolean expireHoldLocked(Appointment appointment, Slot slot, DepositPayment deposit, Instant now) {
        if (appointment.getStatus() != AppointmentStatus.PENDING_PAYMENT || deposit.getExpiresAt().isAfter(now)
                || deposit.getStatus() != DepositStatus.PENDING) {
            return false;
        }
        appointment.setStatus(AppointmentStatus.EXPIRED);
        closeHold(deposit, true, now);
        history.save(AppointmentStatusHistory.builder().appointment(appointment)
                .fromStatus(AppointmentStatus.PENDING_PAYMENT).toStatus(AppointmentStatus.EXPIRED)
                .changedAt(now).note("Hết hạn giữ chỗ").build());
        slots.releaseLocked(slot, appointment.getId(), now);
        return true;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void closeHold(DepositPayment deposit, boolean expired, Instant now) {
        deposit.setStatus(expired ? DepositStatus.EXPIRED : DepositStatus.CANCELLED);
        closeOpenAttempt(deposit, expired ? DepositPaymentAttempt.Status.EXPIRED : DepositPaymentAttempt.Status.CANCELLED);
        event(deposit, expired ? "hold-expired" : "hold-cancelled", expired
                ? DepositPaymentEvent.Type.HOLD_EXPIRED : DepositPaymentEvent.Type.HOLD_CANCELLED, now);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void requestRefundForApplied(DepositPayment deposit, DepositRefund.Reason reason, Instant now) {
        if (deposit == null || deposit.getStatus() != DepositStatus.PAID) {
            return;
        }
        DepositReceipt receipt = receipts.findByDepositIdAndDisposition(
                deposit.getId(), DepositReceipt.Disposition.APPLIED).orElse(null);
        if (receipt != null) {
            requestRefund(receipt, reason, now);
        } else if (!events.existsByDepositIdAndEventKey(deposit.getId(), "legacy-refund-review")) {
            event(deposit, "legacy-refund-review", DepositPaymentEvent.Type.LEGACY_REVIEW_REQUIRED, now);
        }
    }

    private void applyDeposit(Appointment appointment, Slot slot, DepositPayment deposit, DepositReceipt receipt,
                              Instant now) {
        closeOpenAttempt(deposit, DepositPaymentAttempt.Status.CANCELLED);
        deposit.setStatus(DepositStatus.PAID);
        deposit.setPaidAt(now);
        deposit.setReceivedAmount(receipt.getAmountVnd());
        appointment.setStatus(AppointmentStatus.PENDING);
        appointment.setExpiresAt(deposit.getPolicySnapshot().confirmBy(now, DepositHoldService.slotStart(slot)));
        history.save(AppointmentStatusHistory.builder().appointment(appointment)
                .fromStatus(AppointmentStatus.PENDING_PAYMENT).toStatus(AppointmentStatus.PENDING)
                .changedAt(now).note("Đã xác minh tiền đặt cọc").build());
        notifications.push(appointment.getDoctor().getUser(), NotificationType.APPOINTMENT_BOOKED,
                "Có lịch hẹn mới", "Bệnh nhân đã đặt cọc cho lịch " + slot.getSlotDate() + " " + slot.getStartTime());
    }

    private void closeOpenAttempt(DepositPayment deposit, DepositPaymentAttempt.Status status) {
        attempts.findFirstByDepositIdAndStatusOrderByIdDesc(deposit.getId(), DepositPaymentAttempt.Status.PENDING)
                .ifPresent(attempt -> {
                    attempt.setStatus(status);
                    attempt.setNextReconcileAt(holds.now());
                });
    }

    private void requestRefund(DepositReceipt receipt, DepositRefund.Reason reason, Instant now) {
        if (refunds.existsByReceiptId(receipt.getId())) {
            return;
        }
        DepositRefund refund = refunds.save(DepositRefund.builder().receipt(receipt).reasonCode(reason)
                .status(DepositRefund.Status.REQUESTED).createdAt(now).nextActionAt(now).build());
        event(receipt.getDeposit(), "refund:" + refund.getId(), DepositPaymentEvent.Type.REFUND_REQUESTED, now);
    }

    private DepositReceipt.Disposition classify(VerifiedReceipt proof, Appointment appointment, Slot slot,
                                                DepositPayment deposit, Instant now) {
        if (deposit.getAmount() != proof.amountVnd()) {
            return DepositReceipt.Disposition.AMOUNT_MISMATCH;
        }
        if (deposit.getStatus() == DepositStatus.PAID) {
            return DepositReceipt.Disposition.EXTRA_PAYMENT;
        }
        return eligible(appointment, slot, deposit, now)
                ? DepositReceipt.Disposition.APPLIED : DepositReceipt.Disposition.LATE;
    }

    private boolean eligible(Appointment appointment, Slot slot, DepositPayment deposit, Instant now) {
        return DepositHoldService.PROVIDER.equals(deposit.getProvider()) && deposit.getPolicySnapshot() != null
                && deposit.getStatus() == DepositStatus.PENDING && deposit.getExpiresAt().isAfter(now)
                && appointment.getStatus() == AppointmentStatus.PENDING_PAYMENT && slots.stillOwns(appointment, slot);
    }

    private Appointment lockAppointment(Long id) {
        return appointments.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy lịch"));
    }

    private DepositPayment lockDeposit(Long appointmentId) {
        return deposits.findByAppointmentIdForUpdate(appointmentId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy khoản cọc"));
    }

    private void event(DepositPayment deposit, String key, DepositPaymentEvent.Type type, Instant at) {
        events.save(DepositPaymentEvent.builder().deposit(deposit).eventKey(key).eventType(type).recordedAt(at).build());
    }

    record VerifiedReceipt(String merchantCode, String txnRef, String gatewayTransactionNo,
                           long amountVnd, Instant gatewayPaidAt) {
        VerifiedReceipt {
            if (merchantCode == null || !merchantCode.matches("[A-Za-z0-9]{8}")
                    || txnRef == null || !txnRef.matches("[A-Za-z0-9]{1,100}")
                    || gatewayTransactionNo == null || !gatewayTransactionNo.matches("[0-9]{1,15}")
                    || amountVnd <= 0) {
                throw new IllegalArgumentException("Invalid verified receipt fields");
            }
        }
    }

    record ReceiptHandling(DepositReceipt receipt, boolean repeated) {}
}
