package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionRefundProviderStatus;
import com.java.bukae.user.service.payment.RefundOutcome;
import com.java.bukae.user.service.payment.SubscriptionRefundPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionRefundApplicationService {
    private final SubscriptionRefundTransactionService transactionService;
    private final SubscriptionRefundPort refundPort;
    private final Clock applicationClock;

    public Subscription requestRefund(UUID subscriptionId) {
        return requestRefund(null, subscriptionId);
    }

    public Subscription requestRefund(UUID userId, UUID subscriptionId) {
        return requestRefund(userId, subscriptionId, null);
    }

    public Subscription requestRefund(UUID userId, UUID subscriptionId, long expectedAmountKrw) {
        return requestRefund(userId, subscriptionId, Long.valueOf(expectedAmountKrw));
    }

    private Subscription requestRefund(UUID userId, UUID subscriptionId, Long expectedAmountKrw) {
        if (!refundPort.enabled()) {
            throw new BusinessException(ErrorCode.SUBSCRIPTION_REFUND_DISABLED);
        }
        SubscriptionRefundPreparation preparation;
        if (userId == null) {
            preparation = transactionService.prepare(subscriptionId, now());
        } else if (expectedAmountKrw == null) {
            preparation = transactionService.prepare(userId, subscriptionId, now());
        } else {
            preparation = transactionService.prepare(userId, subscriptionId, now(), expectedAmountKrw);
        }
        if (preparation.providerStatus() != SubscriptionRefundProviderStatus.PREPARED) {
            return userId == null ? reconcileRefund(subscriptionId) : reconcileRefund(userId, subscriptionId);
        }
        preparation = transactionService.markProviderCallStarted(subscriptionId, preparation.attemptId());
        RefundOutcome outcome;
        try {
            outcome = refundPort.refund(subscriptionId, preparation.amountKrw(), preparation.attemptId());
        } catch (RuntimeException exception) {
            transactionService.recordProviderStatus(subscriptionId, preparation.attemptId(),
                    SubscriptionRefundProviderStatus.UNKNOWN, "SUBSCRIPTION_REFUND_CALL_EXCEPTION");
            return transactionService.markReviewRequired(
                    subscriptionId, preparation.attemptId(), "SUBSCRIPTION_REFUND_CALL_EXCEPTION");
        }
        SubscriptionRefundPreparation recorded = transactionService.recordProviderStatus(
                subscriptionId, preparation.attemptId(), providerStatus(outcome),
                "SUBSCRIPTION_REFUND_PROVIDER_" + outcome.name());
        return resolveRecorded(recorded);
    }

    public Subscription reconcileRefund(UUID subscriptionId) {
        return reconcileRefund(null, subscriptionId);
    }

    public Subscription reconcileRefund(UUID userId, UUID subscriptionId) {
        if (!refundPort.enabled()) {
            throw new BusinessException(ErrorCode.SUBSCRIPTION_REFUND_DISABLED);
        }
        SubscriptionRefundPreparation preparation = userId == null
                ? transactionService.reconciliation(subscriptionId)
                : transactionService.reconciliation(userId, subscriptionId);
        if (preparation.providerStatus() == SubscriptionRefundProviderStatus.SUCCEEDED
                || preparation.providerStatus() == SubscriptionRefundProviderStatus.FAILED) {
            return resolveRecorded(preparation);
        }
        RefundOutcome authoritative;
        try {
            authoritative = refundPort.status(subscriptionId, preparation.amountKrw(), preparation.attemptId());
        } catch (RuntimeException exception) {
            transactionService.recordProviderStatus(subscriptionId, preparation.attemptId(),
                    SubscriptionRefundProviderStatus.UNKNOWN, "SUBSCRIPTION_REFUND_STATUS_EXCEPTION");
            return transactionService.markReviewRequired(
                    subscriptionId, preparation.attemptId(), "SUBSCRIPTION_REFUND_STATUS_EXCEPTION");
        }
        SubscriptionRefundPreparation recorded = transactionService.recordProviderStatus(
                subscriptionId, preparation.attemptId(), providerStatus(authoritative),
                "SUBSCRIPTION_REFUND_RECONCILED_" + authoritative.name());
        return resolveRecorded(recorded);
    }

    public boolean isEnabled() {
        return refundPort.enabled();
    }

    private Subscription resolveRecorded(SubscriptionRefundPreparation preparation) {
        if (preparation.providerStatus() == SubscriptionRefundProviderStatus.SUCCEEDED) {
            try {
                return transactionService.complete(
                        preparation.subscriptionId(), preparation.attemptId(), now());
            } catch (RuntimeException exception) {
                return transactionService.markReviewRequired(
                        preparation.subscriptionId(), preparation.attemptId(),
                        "SUBSCRIPTION_REFUNDED_DB_FINALIZE_FAILED");
            }
        }
        if (preparation.providerStatus() == SubscriptionRefundProviderStatus.FAILED) {
            try {
                return transactionService.compensate(
                        preparation.subscriptionId(), preparation.attemptId(), now(),
                        "SUBSCRIPTION_REFUND_PROVIDER_REJECTED");
            } catch (RuntimeException exception) {
                return transactionService.markReviewRequired(
                        preparation.subscriptionId(), preparation.attemptId(),
                        "SUBSCRIPTION_REFUND_COMPENSATION_FAILED");
            }
        }
        return transactionService.markReviewRequired(
                preparation.subscriptionId(), preparation.attemptId(), "SUBSCRIPTION_REFUND_UNKNOWN");
    }

    private SubscriptionRefundProviderStatus providerStatus(RefundOutcome outcome) {
        return switch (outcome) {
            case SUCCEEDED -> SubscriptionRefundProviderStatus.SUCCEEDED;
            case FAILED -> SubscriptionRefundProviderStatus.FAILED;
            case UNKNOWN -> SubscriptionRefundProviderStatus.UNKNOWN;
        };
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }
}
