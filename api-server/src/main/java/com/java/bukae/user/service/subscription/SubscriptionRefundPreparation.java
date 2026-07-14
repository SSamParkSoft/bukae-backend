package com.java.bukae.user.service.subscription;

import com.java.bukae.user.entity.subscription.SubscriptionRefundProviderStatus;

import java.util.UUID;

public record SubscriptionRefundPreparation(
        UUID subscriptionId, UUID attemptId, long amountKrw,
        SubscriptionRefundProviderStatus providerStatus) { }
