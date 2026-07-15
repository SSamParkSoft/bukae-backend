package com.java.bukae.user.dto.billing;

import com.java.bukae.user.entity.subscription.ProductCode;
import jakarta.validation.constraints.NotNull;

public record SubscriptionPurchaseRequest(
        @NotNull ProductCode productCode
) {
}
