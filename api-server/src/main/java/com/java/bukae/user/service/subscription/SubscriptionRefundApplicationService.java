package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.subscription.Subscription;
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
        if (!refundPort.enabled()) {
            throw new BusinessException(ErrorCode.SUBSCRIPTION_REFUND_DISABLED);
        }
        SubscriptionRefundPreparation preparation = transactionService.prepare(subscriptionId, now());
        RefundOutcome outcome;
        try {
            outcome = refundPort.refund(subscriptionId, preparation.amountKrw(), preparation.attemptId());
        } catch (RuntimeException exception) {
            return transactionService.markReviewRequired(subscriptionId, preparation.attemptId(),
                    "SUBSCRIPTION_REFUND_CALL_EXCEPTION");
        }
        if (outcome == RefundOutcome.SUCCEEDED) {
            try {
                return transactionService.complete(subscriptionId, preparation.attemptId(), now());
            } catch (RuntimeException exception) {
                return transactionService.markReviewRequired(subscriptionId, preparation.attemptId(),
                        "SUBSCRIPTION_REFUNDED_DB_FINALIZE_FAILED");
            }
        }
        if (outcome == RefundOutcome.FAILED) {
            return transactionService.compensate(subscriptionId, preparation.attemptId(), now());
        }
        return transactionService.markReviewRequired(subscriptionId, preparation.attemptId(),
                "SUBSCRIPTION_REFUND_UNKNOWN");
    }

    public boolean isEnabled() {
        return refundPort.enabled();
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }
}
