package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.SubscriptionProductCatalog;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class LocalSubscriptionActivationServiceTest {
    @Test
    void monthlyActivationCreatesUnlimitedSubscriptionWithoutPeriods() {
        LocalDateTime activatedAt = LocalDateTime.of(2026, 7, 14, 10, 30);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        given(subscriptions.existsByUserIdAndStatusIn(any(UUID.class), anyCollection())).willReturn(false);
        given(subscriptions.save(any(Subscription.class))).willAnswer(invocation -> invocation.getArgument(0));
        Clock clock = Clock.fixed(activatedAt.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(),
                ApplicationClockConfig.SEOUL_ZONE);

        Subscription result = new LocalSubscriptionActivationService(
                subscriptions, new SubscriptionProductCatalog(), clock)
                .activate(UUID.randomUUID(), ProductCode.PRO_MONTHLY).subscription();

        assertThat(result.getProductCode()).isEqualTo(ProductCode.PRO_MONTHLY);
        assertThat(result.getTotalPriceKrw()).isEqualTo(15_900L);
        assertThat(result.getTermMonths()).isEqualTo(1);
        assertThat(result.getServiceEndAt()).isEqualTo(activatedAt.plusMonths(1));
        assertThat(result.getPolicyVersion()).isEqualTo("unlimited-v1");
    }
}
