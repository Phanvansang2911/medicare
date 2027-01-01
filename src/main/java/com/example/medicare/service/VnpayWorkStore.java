package com.example.medicare.service;

import com.example.medicare.config.VnpaySandboxProperties;
import com.example.medicare.entity.DepositPaymentAttempt;
import com.example.medicare.entity.DepositPaymentEvent;
import com.example.medicare.entity.DepositReceipt;
import com.example.medicare.entity.DepositRefund;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.DepositPaymentAttemptRepository;
import com.example.medicare.repository.DepositPaymentEventRepository;
import com.example.medicare.repository.DepositRefundRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
class VnpayWorkStore {
    private final DepositPaymentAttemptRepository attempts;
    private final DepositRefundRepository refunds;
    private final DepositPaymentEventRepository events;
    private final DepositHoldService clock;
    private final VnpaySandboxProperties config;

    List<Long> dueAttempts() {
        return attempts.findDueIds(config.getMerchantCode(), clock.now(), batch());
    }

    List<Long> dueRefunds() {
        return refunds.findDueIds(config.getMerchantCode(), clock.now(), batch());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    Optional<Lookup> claimAttempt(Long id) {
        DepositPaymentAttempt attempt = attempts.findByIdForUpdate(id).orElse(null);
        Instant now = clock.now();
        if (attempt == null || !usable(attempt) || attempt.getStatus() == DepositPaymentAttempt.Status.SUCCEEDED
                || attempt.getNextReconcileAt() == null || attempt.getNextReconcileAt().isAfter(now)) {
            return Optional.empty();
        }
        if (!attempt.isManualReconcile()
                && !attempt.getExpiresAt().plus(positive(config.getReconciliationWindow(), Duration.ofHours(24)))
                .isAfter(now)) {
            attempt.setNextReconcileAt(null);
            return Optional.empty();
        }
        attempt.setManualReconcile(false);
        attempt.setNextReconcileAt(nextLookup(now));
        return Optional.of(new Lookup(attempt.getMerchantCode(), attempt.getTxnRef(), attempt.getGatewayCreatedAt()));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    Optional<RefundWork> claimRefund(Long id) {
        DepositRefund refund = refunds.findByIdForUpdate(id).orElse(null);
        Instant now = clock.now();
        if (refund == null || !usable(refund) || refund.getStatus() == DepositRefund.Status.REFUNDED
                || refund.getStatus() == DepositRefund.Status.FAILED
                || (refund.getLockedUntil() != null && refund.getLockedUntil().isAfter(now))
                || (refund.getNextActionAt() != null && refund.getNextActionAt().isAfter(now))) {
            return Optional.empty();
        }
        boolean send = refund.getStatus() == DepositRefund.Status.REQUESTED && refund.getCurrentRequestId() == null;
        if (send) {
            refund.setCurrentRequestId(VnpaySandboxGateway.requestId());
            refund.setStatus(DepositRefund.Status.PROCESSING);
            event(refund, DepositPaymentEvent.Type.REFUND_SENT, now);
        } else {
            // A worker may have died after dispatch or before recording a response. Never send again.
            refund.setStatus(DepositRefund.Status.RECONCILING);
            event(refund, DepositPaymentEvent.Type.REFUND_RECONCILING, now);
        }
        DepositReceipt receipt = refund.getReceipt();
        DepositPaymentAttempt attempt = receipt.getAttempt();
        refund.setGatewayMerchantCode(receipt.getMerchantCode());
        refund.setClaimToken(UUID.randomUUID().toString());
        Instant leaseEnd = now.plus(refundLease());
        refund.setLockedUntil(leaseEnd);
        refund.setNextActionAt(leaseEnd);
        return Optional.of(new RefundWork(id, refund.getClaimToken(), send, refund.getGatewayRefundNo(),
                new VnpaySandboxGateway.RefundOrder(receipt.getMerchantCode(), attempt.getTxnRef(),
                        receipt.getGatewayTransactionNo(), receipt.getAmountVnd(), attempt.getGatewayCreatedAt(),
                        refund.getCurrentRequestId(), now)));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    void finishRefund(RefundWork work, RefundOutcome outcome) {
        DepositRefund refund = refunds.findByIdForUpdate(work.id()).orElse(null);
        if (refund == null || !work.token().equals(refund.getClaimToken())
                || !Objects.equals(work.order().requestId(), refund.getCurrentRequestId())) {
            return;
        }
        Instant now = clock.now();
        refund.setClaimToken(null);
        refund.setLockedUntil(null);
        if (outcome.gatewayRefundNo() != null) {
            refund.setGatewayRefundNo(outcome.gatewayRefundNo());
        }
        switch (outcome.status()) {
            case REFUNDED -> {
                refund.setStatus(DepositRefund.Status.REFUNDED);
                refund.setRefundedAt(outcome.refundedAt() != null ? outcome.refundedAt() : now);
                refund.setNextActionAt(null);
                event(refund, DepositPaymentEvent.Type.REFUND_COMPLETED, now);
            }
            case FAILED -> {
                refund.setStatus(DepositRefund.Status.FAILED);
                refund.setNextActionAt(null);
                event(refund, DepositPaymentEvent.Type.REFUND_FAILED, now);
            }
            case RECONCILING -> {
                refund.setStatus(DepositRefund.Status.RECONCILING);
                refund.setNextActionAt(now.plus(positive(config.getRefundPollInterval(), Duration.ofMinutes(1))));
                event(refund, DepositPaymentEvent.Type.REFUND_RECONCILING, now);
            }
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    void enqueueLookup(Long depositId, Long attemptId) {
        DepositPaymentAttempt attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(VnpayWorkStore::notFound);
        if (!attempt.getDeposit().getId().equals(depositId) || !usable(attempt)) {
            throw notFound();
        }
        if (attempt.getStatus() == DepositPaymentAttempt.Status.SUCCEEDED) {
            throw closed();
        }
        attempt.setManualReconcile(true);
        attempt.setNextReconcileAt(clock.now());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    void enqueueRefundLookup(Long depositId, Long refundId) {
        DepositRefund refund = refunds.findByIdForUpdate(refundId).orElseThrow(VnpayWorkStore::notFound);
        if (!refund.getReceipt().getDeposit().getId().equals(depositId) || !usable(refund)) {
            throw notFound();
        }
        if (refund.getCurrentRequestId() == null || refund.getStatus() == DepositRefund.Status.REFUNDED
                || refund.getStatus() == DepositRefund.Status.FAILED) {
            throw closed();
        }
        Instant now = clock.now();
        if (refund.getStatus() == DepositRefund.Status.RECONCILING
                && (refund.getLockedUntil() == null || !refund.getLockedUntil().isAfter(now))) {
            refund.setNextActionAt(now);
        }
    }

    Instant nextLookup(Instant now) {
        return now.plus(reconcileDelay());
    }

    Duration reconcileDelay() {
        return positive(config.getReconciliationInterval(), Duration.ofSeconds(30));
    }

    private PageRequest batch() {
        return PageRequest.of(0, Math.max(1, Math.min(100, config.getBatchSize())));
    }

    private Duration refundLease() {
        Duration minimum = positive(config.getConnectTimeout(), Duration.ofSeconds(3))
                .plus(positive(config.getReadTimeout(), Duration.ofSeconds(7))).plusSeconds(5);
        Duration configured = positive(config.getRefundLease(), Duration.ofSeconds(30));
        return configured.compareTo(minimum) < 0 ? minimum : configured;
    }

    private static Duration positive(Duration value, Duration fallback) {
        return value != null && !value.isZero() && !value.isNegative() ? value : fallback;
    }

    private boolean usable(DepositPaymentAttempt attempt) {
        return DepositHoldService.PROVIDER.equals(attempt.getDeposit().getProvider())
                && Objects.equals(config.getMerchantCode(), attempt.getMerchantCode());
    }

    private boolean usable(DepositRefund refund) {
        return DepositHoldService.PROVIDER.equals(refund.getReceipt().getDeposit().getProvider())
                && Objects.equals(config.getMerchantCode(), refund.getReceipt().getMerchantCode());
    }

    private void event(DepositRefund refund, DepositPaymentEvent.Type type, Instant at) {
        var deposit = refund.getReceipt().getDeposit();
        String key = "refund:" + refund.getId() + ":" + type + ":" + refund.getCurrentRequestId();
        if (!events.existsByDepositIdAndEventKey(deposit.getId(), key)) {
            events.save(DepositPaymentEvent.builder().deposit(deposit).eventKey(key)
                    .eventType(type).recordedAt(at).build());
        }
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "Không tìm thấy giao dịch Sandbox");
    }

    private static BusinessException closed() {
        return new BusinessException(HttpStatus.CONFLICT, "RECONCILIATION_NOT_APPLICABLE",
                "Giao dịch không chờ đối soát");
    }

    record Lookup(String merchant, String reference, Instant originalCreatedAt) {}

    record RefundWork(Long id, String token, boolean send, String gatewayRefundNo,
                      VnpaySandboxGateway.RefundOrder order) {}

    record RefundOutcome(Status status, String gatewayRefundNo, Instant refundedAt) {
        enum Status { REFUNDED, FAILED, RECONCILING }

        static RefundOutcome uncertain(String number) {
            return new RefundOutcome(Status.RECONCILING, number, null);
        }
    }
}
