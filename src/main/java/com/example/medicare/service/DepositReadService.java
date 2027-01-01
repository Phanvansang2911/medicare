package com.example.medicare.service;

import com.example.medicare.dto.DepositDetailsResponse;
import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.DepositPayment;
import com.example.medicare.entity.DepositPaymentAttempt;
import com.example.medicare.entity.DepositPaymentEvent;
import com.example.medicare.entity.DepositReceipt;
import com.example.medicare.entity.DepositRefund;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.DepositStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.DepositPaymentAttemptRepository;
import com.example.medicare.repository.DepositPaymentEventRepository;
import com.example.medicare.repository.DepositPaymentRepository;
import com.example.medicare.repository.DepositReceiptRepository;
import com.example.medicare.repository.DepositRefundRepository;
import com.example.medicare.security.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DepositReadService {
    private final DepositPaymentRepository deposits;
    private final DepositPaymentAttemptRepository attempts;
    private final DepositRefundRepository refunds;
    private final DepositReceiptRepository receipts;
    private final DepositPaymentEventRepository events;
    private final CurrentUserService currentUser;
    private final DepositHoldService holds;

    public DepositDetailsResponse patientDetails(Long appointmentId) {
        Long patientId = currentUser.getCurrentPatient().getId();
        DepositPayment deposit = deposits.findByAppointmentId(appointmentId)
                .filter(payment -> payment.getAppointment().getPatient().getId().equals(patientId))
                .orElseThrow(DepositReadService::notFound);
        return details(deposit);
    }

    public AdminDetails adminDetails(Long id) {
        DepositPayment deposit = deposits.findById(id).orElseThrow(DepositReadService::notFound);
        List<HistoryItem> history = events.findByDepositIdOrderById(id).stream()
                .map(event -> new HistoryItem(event.getEventType(), event.getRecordedAt())).toList();
        List<AttemptItem> paymentAttempts = attempts.findByDepositIdOrderById(id).stream()
                .map(attempt -> new AttemptItem(attempt.getId(), attempt.getTxnRef(), attempt.getStatus(),
                        attempt.getNextReconcileAt())).toList();
        List<DepositRefund> depositRefunds = refunds.findByReceiptDepositIdOrderById(id);
        Map<Long, DepositRefund.Status> refundByReceipt = depositRefunds.stream()
                .collect(Collectors.toMap(refund -> refund.getReceipt().getId(), DepositRefund::getStatus));
        List<ReceiptItem> verifiedReceipts = receipts.findByDepositIdOrderById(id).stream()
                .map(receipt -> new ReceiptItem(receipt.getId(), receipt.getAttempt().getId(), receipt.getAmountVnd(),
                        receipt.getGatewayTransactionNo(), receipt.getGatewayPaidAt(), receipt.getVerifiedAt(),
                        receipt.getDisposition(), refundByReceipt.get(receipt.getId())))
                .toList();
        return new AdminDetails(id, deposit.getProvider(), details(deposit, depositRefunds), paymentAttempts, history,
                verifiedReceipts);
    }

    private DepositDetailsResponse details(DepositPayment deposit) {
        return details(deposit, refunds.findByReceiptDepositIdOrderById(deposit.getId()));
    }

    private DepositDetailsResponse details(DepositPayment deposit, List<DepositRefund> depositRefunds) {
        Appointment appointment = deposit.getAppointment();
        AppointmentStatus state = appointment.getStatus();
        Instant now = holds.now();
        boolean canModify = now.plusSeconds(holds.policyFor(deposit).cancelMinHours() * 3600L)
                .isBefore(DepositHoldService.slotStart(appointment.getSlot()));
        boolean openHold = state == AppointmentStatus.PENDING_PAYMENT && deposit.getStatus() == DepositStatus.PENDING
                && deposit.getExpiresAt().isAfter(now);
        boolean canCancel = openHold || state == AppointmentStatus.PENDING
                || (state == AppointmentStatus.CONFIRMED && canModify);
        boolean pendingConfirmation = state == AppointmentStatus.PENDING
                && appointment.getExpiresAt() != null && appointment.getExpiresAt().isAfter(now);
        boolean canReschedule = (pendingConfirmation || state == AppointmentStatus.CONFIRMED)
                && canModify && deposit.getStatus() == DepositStatus.PAID;
        return new DepositDetailsResponse(appointment.getId(), state, deposit.getStatus(), deposit.getAmount(),
                deposit.getCurrency(), deposit.getExpiresAt(), appointment.getExpiresAt(), deposit.getPaidAt(),
                attempts.findFirstByDepositIdOrderByIdDesc(deposit.getId())
                        .map(DepositPaymentAttempt::getStatus).orElse(null),
                depositRefunds.stream()
                        .map(r -> new DepositDetailsResponse.RefundSummary(r.getId(), r.getReceipt().getAmountVnd(),
                                r.getStatus(), r.getCreatedAt(), r.getRefundedAt())).toList(),
                new DepositDetailsResponse.Actions(canCancel, canReschedule), now,
                appointment.getDoctor().getUser().getFullName(), appointment.getSlot().getSlotDate(),
                appointment.getSlot().getStartTime(), appointment.getSlot().getEndTime());
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy khoản cọc");
    }

    public record HistoryItem(DepositPaymentEvent.Type event, Instant recordedAt) {}
    public record AttemptItem(Long attemptId, String transactionReference, DepositPaymentAttempt.Status status,
                              Instant nextReconcileAt) {}
    public record ReceiptItem(Long receiptId, Long attemptId, long amountVnd, String gatewayTransactionNo,
                              Instant gatewayPaidAt, Instant verifiedAt, DepositReceipt.Disposition disposition,
                              DepositRefund.Status refundStatus) {}
    public record AdminDetails(Long depositId, String provider, DepositDetailsResponse payment,
                               List<AttemptItem> attempts, List<HistoryItem> events, List<ReceiptItem> receipts) {}
}
