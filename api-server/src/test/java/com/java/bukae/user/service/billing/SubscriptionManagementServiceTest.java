package com.java.bukae.user.service.billing;

import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.subscription.SubscriptionCancellationService;
import com.java.bukae.user.service.subscription.SubscriptionRefundApplicationService;
import org.junit.jupiter.api.Test;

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
                .totalPriceKrw(13_800L).monthlyCredits(7_000L).termMonths(1).periodCount(1)
                .refundPerPeriodKrw(13_800L).policyVersion("v1").build();
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        BillingPaymentMethodRepository methods = mock(BillingPaymentMethodRepository.class);
        when(subscriptions.findTopByUserIdAndStatusInOrderByServiceEndAtDesc(eq(userId), any(Set.class)))
                .thenReturn(Optional.empty());
        when(subscriptions.findTopByUserIdOrderByServiceEndAtDesc(userId)).thenReturn(Optional.of(ended));
        when(methods.findTopByUserIdOrderByRegisteredAtDesc(userId)).thenReturn(Optional.empty());

        SubscriptionManagementService service = new SubscriptionManagementService(
                subscriptions, methods, mock(SubscriptionCancellationService.class),
                mock(SubscriptionRefundApplicationService.class), mock(BillingPaymentMethodRemovalService.class));

        var response = service.current(userId);

        assertThat(response).isNotNull();
        assertThat(response.subscriptionId()).isEqualTo(subscriptionId);
        assertThat(response.productCode()).isEqualTo(ProductCode.PRO_MONTHLY);
        assertThat(response.status()).isEqualTo(SubscriptionStatus.ENDED);
        verify(subscriptions).findTopByUserIdOrderByServiceEndAtDesc(userId);
    }
}
