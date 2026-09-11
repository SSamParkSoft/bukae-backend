package com.java.bukae.user.dto.credit;

import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.time.Period;
import java.util.UUID;

@Schema(description = "사용자 크레딧 계정 응답")
public record CreditAccountResponse(
        long balance,
        String planName,
        CurrentSubscriptionState membershipState,
        boolean purchaseEnabled,
        TopUpEligibility topUpEligibility,
        SubscriptionSnapshot currentSubscription,
        ProductCatalog catalog,
        BucketTotals bucketTotals,
        LocalDateTime nearestExpiry
) {
    /** Compatibility constructor retained for server-side fixtures during the additive rollout. */
    public CreditAccountResponse(long balance, String planName, boolean purchaseEnabled,
                                 TopUpEligibility topUpEligibility, SubscriptionSnapshot currentSubscription,
                                 ProductCatalog catalog, BucketTotals bucketTotals, LocalDateTime nearestExpiry) {
        this(balance, planName, "pro".equals(planName) ? CurrentSubscriptionState.PRO : CurrentSubscriptionState.BETA,
                purchaseEnabled, topUpEligibility, currentSubscription, catalog, bucketTotals, nearestExpiry);
    }
    public enum TopUpEligibilityReason {
        ELIGIBLE,
        PURCHASE_DISABLED,
        NO_CURRENT_SUBSCRIPTION,
        SUBSCRIPTION_NOT_ELIGIBLE
    }

    public record TopUpEligibility(boolean eligible, TopUpEligibilityReason reason) {
    }

    public record SubscriptionSnapshot(
            UUID subscriptionId,
            ProductCode productCode,
            SubscriptionStatus status,
            int termMonths,
            LocalDateTime serviceStartAt,
            LocalDateTime serviceEndAt,
            CurrentPeriod currentPeriod,
            boolean cancellationScheduled,
            LocalDateTime cancellationRequestedAt,
            LocalDateTime cancellationEffectiveAt
    ) {
    }

    public record CurrentPeriod(
            UUID periodId,
            int periodIndex,
            SubscriptionPeriodStatus status,
            LocalDateTime periodStartAt,
            LocalDateTime periodEndAt,
            long creditAmount
    ) {
    }

    public record ProductCatalog(
            String policyVersion,
            BetaProduct beta,
            ProProduct proMonthly,
            ProProduct proSixMonth,
            TopUpProduct topUp
    ) {
    }

    public record BetaProduct(long initialCredits) {
    }

    public record ProProduct(
            ProductCode productCode,
            long priceKrw,
            long monthlyCredits,
            int termMonths,
            int periodCount,
            long refundPerPeriodKrw,
            Period creditValidity
    ) {
    }

    public record TopUpProduct(
            long priceKrw,
            long credits,
            Period creditValidity
    ) {
    }

    public record BucketTotals(
            BucketAmounts beta,
            BucketAmounts proPlan,
            BucketAmounts topUp
    ) {
    }

    public record BucketAmounts(long available, long reserved, long refundHeld) {
    }
}
