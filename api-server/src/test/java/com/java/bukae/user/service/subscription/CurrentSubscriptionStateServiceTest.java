package com.java.bukae.user.service.subscription;

import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class CurrentSubscriptionStateServiceTest {
    @Test
    void expiredActiveSubscriptionWithReviewRenewal_isRecoveryPending() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        BillingRenewalAttemptRepository attempts = mock(BillingRenewalAttemptRepository.class);
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 8, 24, 17, 0);
        Subscription subscription = Subscription.builder().subscriptionId(subscriptionId).userId(userId)
                .productCode(ProductCode.PRO_MONTHLY).status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(now.minusMonths(1)).serviceEndAt(now.minusSeconds(1))
                .totalPriceKrw(15_900L).monthlyCredits(7_000L).termMonths(1).periodCount(1)
                .refundPerPeriodKrw(15_900L).policyVersion("v1").build();
        given(subscriptions.findTopByUserIdOrderByCreatedAtDesc(userId)).willReturn(Optional.of(subscription));
        given(attempts.existsBySourceSubscriptionIdAndStatusIn(subscriptionId,
                java.util.Set.of(BillingRenewalAttemptStatus.PENDING, BillingRenewalAttemptStatus.PROCESSING,
                        BillingRenewalAttemptStatus.REVIEW_REQUIRED))).willReturn(true);

        assertThat(new CurrentSubscriptionStateService(subscriptions, attempts).state(userId, now))
                .isEqualTo(CurrentSubscriptionState.RECOVERY_PENDING);
    }
}
