package com.java.bukae.user.dto.billing;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record SubscriptionRefundRequest(
        @NotNull @Positive Long expectedAmountKrw
) { }
