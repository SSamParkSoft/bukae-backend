package com.java.bukae.user.service.subscription;

import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;

import java.util.List;

public record SubscriptionActivationResult(Subscription subscription, List<SubscriptionPeriod> periods) {
    public SubscriptionActivationResult {
        periods = List.copyOf(periods);
    }
}
