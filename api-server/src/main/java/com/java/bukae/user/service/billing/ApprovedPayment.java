package com.java.bukae.user.service.billing;

import java.time.Instant;

/** Provider-normalized, already verified payment approval. */
public record ApprovedPayment(
        String paymentKey,
        String orderId,
        long amountKrw,
        String currency,
        String receiptUrl,
        Instant approvedAt
) {
}
