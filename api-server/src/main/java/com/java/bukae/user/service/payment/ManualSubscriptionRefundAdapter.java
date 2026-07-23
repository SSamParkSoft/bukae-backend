package com.java.bukae.user.service.payment;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
@Profile({"local", "test"})
public class ManualSubscriptionRefundAdapter implements SubscriptionRefundPort {
    private final ConcurrentMap<UUID, RefundOutcome> outcomes = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, UUID> attempts = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, RefundOutcome> attemptOutcomes = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, Integer> refundCalls = new ConcurrentHashMap<>();

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public RefundOutcome refund(UUID subscriptionId, long amountKrw, UUID attemptId) {
        if (subscriptionId == null || amountKrw <= 0 || attemptId == null) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        UUID existing = attempts.putIfAbsent(subscriptionId, attemptId);
        if (existing != null && !existing.equals(attemptId)) {
            if (attemptOutcomes.get(existing) == RefundOutcome.FAILED) {
                attempts.replace(subscriptionId, existing, attemptId);
            } else {
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
            }
        }
        refundCalls.merge(subscriptionId, 1, Integer::sum);
        RefundOutcome outcome = outcomes.getOrDefault(subscriptionId, RefundOutcome.UNKNOWN);
        attemptOutcomes.put(attemptId, outcome);
        return outcome;
    }

    @Override
    public RefundOutcome status(UUID subscriptionId, long amountKrw, UUID attemptId) {
        if (subscriptionId == null || attemptId == null || !attemptId.equals(attempts.get(subscriptionId))) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        RefundOutcome recorded = attemptOutcomes.getOrDefault(attemptId, RefundOutcome.UNKNOWN);
        if (recorded == RefundOutcome.SUCCEEDED || recorded == RefundOutcome.FAILED) return recorded;
        return outcomes.getOrDefault(subscriptionId, RefundOutcome.UNKNOWN);
    }

    public void setOutcome(UUID subscriptionId, RefundOutcome outcome) {
        if (subscriptionId == null || outcome == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        outcomes.put(subscriptionId, outcome);
    }

    public int refundCallCount(UUID subscriptionId) {
        return refundCalls.getOrDefault(subscriptionId, 0);
    }
}
