package com.java.bukae.user.dto.billing;

import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.ProductCode;

import java.util.UUID;

public record SubscriptionPurchaseResponse(
        UUID paymentTransactionId,
        UUID subscriptionId,
        ProductCode productCode,
        PaymentTransactionStatus status,
        long amountKrw,
        long grantedCredits
) {
}
