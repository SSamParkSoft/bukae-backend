package com.java.bukae.user.service.subscription;

import java.util.UUID;

public record SubscriptionRefundPreparation(UUID subscriptionId, UUID attemptId, long amountKrw) { }
