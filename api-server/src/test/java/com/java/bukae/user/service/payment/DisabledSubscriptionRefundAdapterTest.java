package com.java.bukae.user.service.payment;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DisabledSubscriptionRefundAdapterTest {
    @Test
    void refund_shouldFailClosed() {
        assertThatThrownBy(() -> new DisabledSubscriptionRefundAdapter()
                .refund(UUID.randomUUID(), 6_900L, UUID.randomUUID()))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.SUBSCRIPTION_REFUND_DISABLED);
    }
}
