package com.java.bukae.user.service.subscription;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.CreditLedgerService;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SubscriptionRefundTransactionServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SUBSCRIPTION_ID = UUID.randomUUID();

    @Test
    void prepareRefusesRenewalInFlightBeforePeriodOrCreditMutation() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        CreditLedgerService ledger = mock(CreditLedgerService.class);
        SubscriptionRefundPolicy policy = mock(SubscriptionRefundPolicy.class);
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        BillingRenewalAttemptRepository attempts = mock(BillingRenewalAttemptRepository.class);
        Subscription source = Subscription.builder()
                .subscriptionId(SUBSCRIPTION_ID).userId(USER_ID).productCode(ProductCode.PRO_SIX_MONTH)
                .status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(LocalDateTime.of(2026, 7, 1, 0, 0))
                .serviceEndAt(LocalDateTime.of(2026, 12, 31, 0, 0))
                .totalPriceKrw(41_400L).monthlyCredits(7_000L).termMonths(6).periodCount(6)
                .refundPerPeriodKrw(6_900L).policyVersion("v1").build();
        when(subscriptions.findByIdForUpdate(SUBSCRIPTION_ID)).thenReturn(Optional.of(source));
        when(attempts.existsBySourceSubscriptionIdAndStatusIn(eq(SUBSCRIPTION_ID), any()))
                .thenReturn(true);

        SubscriptionRefundTransactionService service = new SubscriptionRefundTransactionService(
                subscriptions, periods, ledger, policy, fence, attempts);

        assertThatThrownBy(() -> service.prepare(USER_ID, SUBSCRIPTION_ID,
                LocalDateTime.of(2026, 7, 23, 12, 0)))
                .isInstanceOf(BusinessException.class);
        verify(fence).requireActiveForAccountMutation(USER_ID);
        verify(subscriptions).findByIdForUpdate(SUBSCRIPTION_ID);
        verify(attempts).existsBySourceSubscriptionIdAndStatusIn(eq(SUBSCRIPTION_ID), any());
        verifyNoInteractions(periods, ledger, policy);
        org.assertj.core.api.Assertions.assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
    }
}
