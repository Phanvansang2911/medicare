package com.example.medicare.service;

import com.example.medicare.config.VnpaySandboxProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Set;

import static com.example.medicare.service.VnpayWorkStore.RefundOutcome;
import static com.example.medicare.service.VnpayWorkStore.RefundWork;

@Component
@RequiredArgsConstructor
@Slf4j
class VnpayWorkers {
    private static final Set<String> REFUSALS = Set.of("02", "03", "91", "95", "97");
    private final VnpaySandboxProperties config;
    private final VnpaySandboxGateway gateway;
    private final VnpayWorkStore store;
    private final DepositPaymentService payments;
    private final DepositHoldService clock;

    @Scheduled(fixedDelayString = "${medicare.vnpay.worker-poll-ms:5000}",
            initialDelayString = "${medicare.vnpay.worker-initial-delay-ms:0}")
    public void poll() {
        if (config.reconciliationReady()) {
            store.dueAttempts().forEach(this::processAttempt);
        }
        if (config.refundWorkerReady()) {
            store.dueRefunds().forEach(this::processRefund);
        }
    }

    void processAttempt(Long id) {
        if (!config.reconciliationReady()) {
            return;
        }
        try {
            var lookup = store.claimAttempt(id).orElse(null);
            if (lookup == null) {
                return;
            }
            var result = gateway.query(lookup.merchant(), lookup.reference(), lookup.originalCreatedAt(), null);
            if (result.paymentSucceeded()) {
                payments.handleVerifiedReceipt(new DepositPaymentService.VerifiedReceipt(lookup.merchant(),
                        lookup.reference(), result.transactionNo(), result.amountVnd(), result.paidAt()));
            } else if ("00".equals(result.code()) && "01".equals(result.type()) && "02".equals(result.status())) {
                payments.noteGatewayFailure(lookup.merchant(), lookup.reference(), store.nextLookup(clock.now()));
            }
        } catch (RuntimeException failure) {
            log.warn("VNPAY Sandbox lookup will be reconciled again for attempt {}", id);
        }
    }

    void processRefund(Long id) {
        if (!config.refundWorkerReady()) {
            return;
        }
        try {
            var work = store.claimRefund(id).orElse(null);
            if (work == null) {
                return;
            }
            RefundOutcome outcome;
            try {
                outcome = work.send() ? classifySubmission(work, gateway.refund(work.order())) : reconcile(work);
            } catch (VnpaySandboxGateway.GatewayException uncertain) {
                outcome = RefundOutcome.uncertain(work.gatewayRefundNo());
                log.warn("VNPAY Sandbox refund requires reconciliation for refund {}", id);
            }
            store.finishRefund(work, outcome);
        } catch (RuntimeException failure) {
            // Recovery of an expired claim is read-only, including after a failed database commit.
            log.warn("VNPAY Sandbox refund claim will be recovered for refund {}", id);
        }
    }

    private RefundOutcome reconcile(RefundWork work) {
        var order = work.order();
        String known = work.gatewayRefundNo();
        var result = gateway.query(order.merchant(), order.reference(), order.originalCreatedAt(),
                known != null ? known : order.originalTransactionNo());
        // A lookup by payment order or original debit alone does not identify a specific refund.
        if (known == null || !known.equals(result.transactionNo()) || !matchesRefund(work, result)) {
            return RefundOutcome.uncertain(known);
        }
        if (result.refundSucceeded()) {
            return new RefundOutcome(RefundOutcome.Status.REFUNDED, known, result.paidAt());
        }
        if ("00".equals(result.code()) && "09".equals(result.status())) {
            return new RefundOutcome(RefundOutcome.Status.FAILED, known, null);
        }
        return RefundOutcome.uncertain(known);
    }

    private RefundOutcome classifySubmission(RefundWork work, VnpaySandboxGateway.Result result) {
        if (!matchesRefund(work, result)) {
            return REFUSALS.contains(result.code())
                    ? new RefundOutcome(RefundOutcome.Status.FAILED, null, null) : RefundOutcome.uncertain(null);
        }
        if (result.refundSucceeded()) {
            return new RefundOutcome(RefundOutcome.Status.REFUNDED, result.transactionNo(), result.paidAt());
        }
        if (REFUSALS.contains(result.code()) || ("00".equals(result.code()) && "09".equals(result.status()))) {
            return new RefundOutcome(RefundOutcome.Status.FAILED, result.transactionNo(), null);
        }
        return RefundOutcome.uncertain(result.transactionNo());
    }

    private boolean matchesRefund(RefundWork work, VnpaySandboxGateway.Result result) {
        return "02".equals(result.type()) && result.amountVnd() != null
                && result.amountVnd() == work.order().amountVnd()
                && VnpayProtocol.transactionNumber(result.transactionNo())
                && !work.order().originalTransactionNo().equals(result.transactionNo());
    }
}
