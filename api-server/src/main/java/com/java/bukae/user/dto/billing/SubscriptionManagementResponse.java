package com.java.bukae.user.dto.billing;

import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;

import java.time.LocalDateTime;
import java.util.UUID;

/** Persisted subscription/payment state exposed to the account settings UI. */
public record SubscriptionManagementResponse(
        UUID subscriptionId,
        ProductCode productCode,
        SubscriptionStatus status,
        CurrentSubscriptionState membershipState,
        LocalDateTime serviceEndAt,
        LocalDateTime nextBillingAt,
        boolean cancellationScheduled,
        LocalDateTime cancellationRequestedAt,
        LocalDateTime cancellationEffectiveAt,
        PaymentMethodSummary paymentMethod,
        RefundSummary refund,
        boolean reRegistrationRequired
) {
    public SubscriptionManagementResponse(UUID subscriptionId, ProductCode productCode, SubscriptionStatus status,
                                          LocalDateTime serviceEndAt, LocalDateTime nextBillingAt,
                                          boolean cancellationScheduled, LocalDateTime cancellationRequestedAt,
                                          LocalDateTime cancellationEffectiveAt, PaymentMethodSummary paymentMethod,
                                          RefundSummary refund, boolean reRegistrationRequired) {
        this(subscriptionId, productCode, status,
                subscriptionId == null ? CurrentSubscriptionState.BETA : CurrentSubscriptionState.PRO,
                serviceEndAt, nextBillingAt, cancellationScheduled, cancellationRequestedAt,
                cancellationEffectiveAt, paymentMethod, refund, reRegistrationRequired);
    }
    public static SubscriptionManagementResponse empty() {
        return new SubscriptionManagementResponse(null, null, null, CurrentSubscriptionState.BETA, null, null, false,
                null, null, null, new RefundSummary(0L, BillingRefundStatus.NONE, null), false);
    }

    public record PaymentMethodSummary(
            UUID paymentMethodId,
            String provider,
            String status,
            String cardCompany,
            String cardNumberMasked,
            boolean reRegistrationRequired
    ) { }

    public record RefundSummary(
            long amountKrw,
            BillingRefundStatus status,
            String reviewReason
    ) { }
}
