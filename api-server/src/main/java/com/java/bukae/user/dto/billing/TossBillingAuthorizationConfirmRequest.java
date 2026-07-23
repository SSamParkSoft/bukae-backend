package com.java.bukae.user.dto.billing;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record TossBillingAuthorizationConfirmRequest(
        @NotNull UUID checkoutSessionId,
        @NotBlank String authKey,
        @NotBlank String customerKey
) {
}
