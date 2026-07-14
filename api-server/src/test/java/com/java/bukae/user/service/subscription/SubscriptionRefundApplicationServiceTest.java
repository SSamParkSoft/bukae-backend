package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.service.payment.SubscriptionRefundPort;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class SubscriptionRefundApplicationServiceTest {
    @Test
    void disabledPort_shouldFailBeforeDatabasePreparation() {
        SubscriptionRefundTransactionService transactions = mock(SubscriptionRefundTransactionService.class);
        SubscriptionRefundPort port = mock(SubscriptionRefundPort.class);
        when(port.enabled()).thenReturn(false);
        Clock clock = Clock.fixed(Instant.parse("2026-07-14T01:00:00Z"), ApplicationClockConfig.SEOUL_ZONE);
        SubscriptionRefundApplicationService service =
                new SubscriptionRefundApplicationService(transactions, port, clock);

        assertThatThrownBy(() -> service.requestRefund(UUID.randomUUID()))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.SUBSCRIPTION_REFUND_DISABLED);
        verifyNoInteractions(transactions);
    }
}
