package com.java.bukae.user.dto.plan;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;

import java.time.LocalDateTime;
import java.util.UUID;

public record UserPlanResponse(
        String planName,
        CurrentSubscriptionState membershipState,
        boolean purchaseEnabled,
        CurrentSubscription currentSubscription,
        @JsonInclude(JsonInclude.Include.NON_NULL) Gift gift,
        Catalog catalog,
        BetaTrial betaTrial,
        Entitlements entitlements
) {
    public record Gift(LocalDateTime startsAt, LocalDateTime endsAt) {
    }

    public record CurrentSubscription(
            UUID subscriptionId,
            ProductCode productCode,
            SubscriptionStatus status,
            int termMonths,
            LocalDateTime serviceStartAt,
            LocalDateTime serviceEndAt,
            boolean cancellationScheduled,
            LocalDateTime cancellationRequestedAt,
            LocalDateTime cancellationEffectiveAt
    ) {
    }

    public record Catalog(
            String policyVersion,
            BetaProduct beta,
            ProProduct proMonthly,
            ProProduct proSixMonth
    ) {
    }

    public record BetaProduct(int analysisLimit) {
    }

    public record ProProduct(BillingProductCode productCode, long priceKrw, int termMonths) {
    }

    public record Entitlements(boolean referenceAnalysis, boolean proFeatures, boolean adminAccess) {
    }
}
