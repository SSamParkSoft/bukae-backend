package com.java.bukae.user.dto.billing;

import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.ProductCode;

import java.time.LocalDateTime;
import java.util.UUID;

public record BillingTransactionSummaryResponse(
        UUID paymentTransactionId,
        ProductCode productCode,
        PaymentTransactionStatus status,
        long amountKrw,
        String currency,
        LocalDateTime paidAt,
        LocalDateTime createdAt,
        boolean testPayment
) {
}
