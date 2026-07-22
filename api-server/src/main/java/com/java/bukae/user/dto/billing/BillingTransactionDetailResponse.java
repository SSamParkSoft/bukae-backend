package com.java.bukae.user.dto.billing;

import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.billing.BillingProductCode;

import java.time.LocalDateTime;
import java.util.UUID;

public record BillingTransactionDetailResponse(
        UUID paymentTransactionId,
        String displayReference,
        BillingProductCode productCode,
        PaymentTransactionStatus status,
        long amountKrw,
        String currency,
        LocalDateTime paidAt,
        LocalDateTime createdAt,
        LocalDateTime statusChangedAt,
        LocalDateTime serviceStartAt,
        LocalDateTime serviceEndAt,
        long refundedAmountKrw,
        long remainingAmountKrw,
        BillingRefundStatus refundStatus,
        boolean testPayment,
        String receiptUrl
) {
}
