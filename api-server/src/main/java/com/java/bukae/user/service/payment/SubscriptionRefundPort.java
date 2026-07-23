package com.java.bukae.user.service.payment;

import java.util.UUID;

public interface SubscriptionRefundPort {
    boolean enabled();
    RefundOutcome refund(UUID subscriptionId, long amountKrw, UUID attemptId);

    /** Reconcile the exact amount prepared for this refund attempt. */
    RefundOutcome status(UUID subscriptionId, long amountKrw, UUID attemptId);

    /** Compatibility for callers created before amount-aware reconciliation. */
    default RefundOutcome status(UUID subscriptionId, UUID attemptId) {
        return status(subscriptionId, -1L, attemptId);
    }
}
