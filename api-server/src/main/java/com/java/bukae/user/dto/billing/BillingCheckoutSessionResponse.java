package com.java.bukae.user.dto.billing;

import com.java.bukae.user.entity.billing.BillingFlow;

import java.time.Instant;
import java.util.UUID;

public record BillingCheckoutSessionResponse(
        UUID checkoutSessionId,
        String provider,
        BillingFlow flow,
        String clientKey,
        String customerKey,
        String orderId,
        String orderName,
        long amount,
        String currency,
        String successUrl,
        String failUrl,
        Instant expiresAt
) {
}
