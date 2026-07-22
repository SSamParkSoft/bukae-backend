package com.java.bukae.user.dto.billing;

import com.java.bukae.user.entity.billing.BillingProductCode;
import jakarta.validation.constraints.NotNull;

public record BillingCheckoutSessionRequest(
        @NotNull BillingProductCode productCode
) {
}
