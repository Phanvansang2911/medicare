package com.example.medicare.service;

import com.example.medicare.config.VnpaySandboxProperties;
import com.example.medicare.dto.DepositCheckoutResponse;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.AppointmentRepository;
import com.example.medicare.repository.DepositPaymentAttemptRepository;
import com.example.medicare.security.CurrentUserService;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class VnpayPayments {
    private static final Set<String> PAY_FAILURES = Set.of("09", "10", "11", "24", "51", "65", "75", "79");
    private final VnpaySandboxProperties config;
    private final VnpaySandboxGateway gateway;
    private final DepositPaymentService payments;
    private final DepositHoldService clock;
    private final VnpayWorkStore work;
    private final AppointmentRepository appointments;
    private final DepositPaymentAttemptRepository attempts;
    private final CurrentUserService currentUser;

    public DepositCheckoutResponse checkout(Long appointmentId, String ip) {
        Long patientId = currentUser.getCurrentPatient().getId();
        if (!appointments.existsByIdAndPatientId(appointmentId, patientId)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy lịch");
        }
        if (!config.checkoutReady()) {
            throw unavailable();
        }
        if (!VnpaySandboxProperties.validIp(ip)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_CLIENT_IP", "Địa chỉ thanh toán không hợp lệ");
        }
        var order = payments.openCheckout(appointmentId, patientId, config.getMerchantCode(), ip, work.reconcileDelay());
        return new DepositCheckoutResponse(appointmentId, order.reference(), gateway.checkout(order),
                order.amountVnd(), order.expiresAt(), clock.now());
    }

    public IpnReply ipn(String query) {
        try {
            VnpaySandboxGateway.PaymentNotice notice = gateway.verifyIpn(query);
            Long expected = attempts.findExpectedAmount(notice.merchant(), notice.reference()).orElse(null);
            if (expected == null) {
                return new IpnReply("01", "Order not found");
            }
            boolean amountMismatch = expected != notice.amountVnd();
            if (notice.paid()) {
                var handled = payments.handleVerifiedReceipt(new DepositPaymentService.VerifiedReceipt(
                        notice.merchant(), notice.reference(), notice.transactionNo(), notice.amountVnd(), notice.paidAt()));
                if (amountMismatch) {
                    return new IpnReply("04", "Invalid amount");
                }
                return handled.repeated() ? new IpnReply("02", "Order already confirmed")
                        : new IpnReply("00", "Confirm Success");
            }
            if (amountMismatch) {
                return new IpnReply("04", "Invalid amount");
            }
            if ("02".equals(notice.status()) && PAY_FAILURES.contains(notice.responseCode())) {
                boolean recorded = payments.noteGatewayFailure(notice.merchant(), notice.reference(),
                        work.nextLookup(clock.now()));
                return recorded ? new IpnReply("00", "Confirm Success") : new IpnReply("02", "Order already confirmed");
            }
            return new IpnReply("99", "Transaction requires reconciliation");
        } catch (VnpaySandboxGateway.BadSignature invalid) {
            return new IpnReply("97", "Invalid signature");
        } catch (IllegalArgumentException invalid) {
            return new IpnReply("99", "Invalid transaction data");
        } catch (RuntimeException failure) {
            log.warn("VNPAY Sandbox IPN could not be processed");
            return new IpnReply("99", "Processing unavailable");
        }
    }

    public ReconciliationQueued schedule(Long depositId, ReconciliationTarget type, Long targetId) {
        if (!config.transactionReady()) {
            throw unavailable();
        }
        switch (type) {
            case PAYMENT_ATTEMPT -> work.enqueueLookup(depositId, targetId);
            case REFUND -> work.enqueueRefundLookup(depositId, targetId);
        }
        return new ReconciliationQueued(depositId, targetId, "QUEUED", clock.now());
    }

    private static BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_UNAVAILABLE",
                "VNPAY Sandbox chưa sẵn sàng");
    }

    public enum ReconciliationTarget { PAYMENT_ATTEMPT, REFUND }

    public record IpnReply(@JsonProperty("RspCode") String code, @JsonProperty("Message") String message) {}

    public record ReconciliationQueued(Long depositId, Long targetId, String status, Instant requestedAt) {}
}
