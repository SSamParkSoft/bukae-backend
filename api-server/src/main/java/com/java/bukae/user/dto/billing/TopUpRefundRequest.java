package com.java.bukae.user.dto.billing;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record TopUpRefundRequest(@NotNull @Positive Long expectedAmountKrw) {
}
