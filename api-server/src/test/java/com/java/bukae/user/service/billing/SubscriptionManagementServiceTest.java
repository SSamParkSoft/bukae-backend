package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
import com.java.bukae.user.service.subscription.SubscriptionCancellationService;
import com.java.bukae.user.service.subscription.SubscriptionRefundApplicationService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SubscriptionManagementServiceTest {
    @Test
    void currentFallsBackToLatestEndedSubscriptionForPaymentMethodManagement() {
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        Subscription ended = Subscription.builder()
                .subscriptionId(subscriptionId).userId(userId).productCode(ProductCode.PRO_MONTHLY)
                .status(SubscriptionStatus.ENDED)
                .serviceStartAt(LocalDateTime.of(2026, 6, 1, 0, 0))
                .serviceEndAt(LocalDateTime.of(2026, 7, 1, 0, 0))
                .totalPriceKrw(15_900L).termMonths(1).policyVersion("unlimited-v1").build();
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        BillingPaymentMethodRepository methods = mock(BillingPaymentMethodRepository.class);
        when(subscriptions.findTopByUserIdAndStatusInOrderByServiceEndAtDesc(eq(userId), any(Set.class)))
                .thenReturn(Optional.empty());
        when(subscriptions.findTopByUserIdOrderByServiceEndAtDesc(userId)).thenReturn(Optional.of(ended));
        when(methods.findTopByUserIdOrderByRegisteredAtDesc(userId)).thenReturn(Optional.empty());

        SubscriptionManagementService service = new SubscriptionManagementService(
                subscriptions, methods, mock(SubscriptionCancellationService.class),
                mock(SubscriptionRefundApplicationService.class), mock(BillingPaymentMethodRemovalService.class),
                mock(CurrentSubscriptionStateService.class), Clock.system(ApplicationClockConfig.SEOUL_ZONE));

        var response = service.current(userId);

        assertThat(response).isNotNull();
        assertThat(response.subscriptionId()).isEqualTo(subscriptionId);
        assertThat(response.productCode()).isEqualTo(ProductCode.PRO_MONTHLY);
        assertThat(response.status()).isEqualTo(SubscriptionStatus.ENDED);
        verify(subscriptions).findTopByUserIdOrderByServiceEndAtDesc(userId);
    }

    @Test
    void managementUsesGiftEndForRenewalAndCancellationDuringTheGift() {
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        LocalDateTime paidEnd = LocalDateTime.of(2026, 7, 1, 0, 0);
        LocalDateTime giftEnd = paidEnd.plusDays(30);
        LocalDateTime duringGift = paidEnd.plusDays(1);
        Subscription source = Subscription.builder()
                .subscriptionId(subscriptionId).userId(userId).productCode(ProductCode.PRO_MONTHLY)
                .status(SubscriptionStatus.ACTIVE).serviceStartAt(paidEnd.minusMonths(1)).serviceEndAt(paidEnd)
                .totalPriceKrw(15_900L).termMonths(1).policyVersion("unlimited-v1").build();
        source.deferRenewalUntil(giftEnd);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        BillingPaymentMethodRepository methods = mock(BillingPaymentMethodRepository.class);
        CurrentSubscriptionStateService states = mock(CurrentSubscriptionStateService.class);
        when(subscriptions.findTopByUserIdAndStatusInOrderByServiceEndAtDesc(eq(userId), anySet()))
                .thenReturn(Optional.of(source));
        when(states.state(userId, duringGift)).thenReturn(CurrentSubscriptionState.BETA);
        Clock clock = Clock.fixed(duringGift.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(),
                ApplicationClockConfig.SEOUL_ZONE);
        SubscriptionManagementService service = new SubscriptionManagementService(subscriptions, methods,
                mock(SubscriptionCancellationService.class), mock(SubscriptionRefundApplicationService.class),
                mock(BillingPaymentMethodRemovalService.class), states, clock);

        var active = service.current(userId);
        assertThat(active.membershipState()).isEqualTo(CurrentSubscriptionState.PRO);
        assertThat(active.serviceEndAt()).isEqualTo(giftEnd);
        assertThat(active.nextBillingAt()).isEqualTo(giftEnd);

        source.scheduleCancellation(duringGift);
        var scheduled = service.current(userId);
        assertThat(scheduled.membershipState()).isEqualTo(CurrentSubscriptionState.PRO);
        assertThat(scheduled.nextBillingAt()).isNull();
        assertThat(scheduled.cancellationEffectiveAt()).isEqualTo(giftEnd);
        assertThat(source.getServiceEndAt()).isEqualTo(paidEnd);
    }
}
