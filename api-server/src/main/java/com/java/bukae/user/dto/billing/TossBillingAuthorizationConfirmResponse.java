package com.java.bukae.user.dto.billing;

import java.util.UUID;

public record TossBillingAuthorizationConfirmResponse(
        UUID checkoutSessionId,
        String status,
        UUID paymentTransactionId,
        UUID subscriptionId,
        long grantedCredits
) {
}
