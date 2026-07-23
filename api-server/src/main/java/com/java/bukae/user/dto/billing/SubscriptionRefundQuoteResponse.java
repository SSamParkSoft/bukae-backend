package com.java.bukae.user.dto.billing;

public record SubscriptionRefundQuoteResponse(
        boolean eligible,
        long amountKrw,
        String reason
) { }
