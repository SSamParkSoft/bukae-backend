package com.java.bukae.user.service.payment;

import java.util.UUID;

public interface SubscriptionRefundPort {
    boolean enabled();
    RefundOutcome refund(UUID subscriptionId, long amountKrw, UUID attemptId);
    RefundOutcome status(UUID subscriptionId, UUID attemptId);
}
