package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.BillingKeyCipher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class TossSubscriptionChargeTransactionServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-07-23T00:00:00Z");

    private BillingCheckoutSessionRepository sessionRepository;
    private BillingPaymentMethodRepository paymentMethodRepository;
    private PaymentTransactionRepository transactionRepository;
    private SubscriptionRepository subscriptionRepository;
    private AccountLifecycleFence lifecycleFence;
    private TossSubscriptionChargeTransactionService service;

    @BeforeEach
    void setUp() {
        sessionRepository = mock(BillingCheckoutSessionRepository.class);
        paymentMethodRepository = mock(BillingPaymentMethodRepository.class);
        transactionRepository = mock(PaymentTransactionRepository.class);
        subscriptionRepository = mock(SubscriptionRepository.class);
        lifecycleFence = mock(AccountLifecycleFence.class);
        service = new TossSubscriptionChargeTransactionService(
                sessionRepository, paymentMethodRepository, transactionRepository, subscriptionRepository,
                mock(BillingKeyCipher.class), new CreditPolicyCatalogV1(), lifecycleFence,
                Clock.fixed(NOW, ApplicationClockConfig.SEOUL_ZONE));
    }

    @Test
    void activeSubscriptionIsCheckedBeforeChargeClaim() {
        BillingCheckoutSession session = session(BillingCheckoutStatus.AUTHENTICATED);
        PaymentTransaction transaction = transaction(USER_ID, BillingProductCode.PRO_MONTHLY, 13_800L);
        given(sessionRepository.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));
        given(transactionRepository.findByProviderOrderIdForUpdate(session.getProviderOrderId()))
                .willReturn(Optional.of(transaction));
        given(subscriptionRepository.existsByUserIdAndStatusIn(any(), any())).willReturn(true);

        var result = service.claim(USER_ID, SESSION_ID, session.getCustomerKey());

        assertThat(result.outcome()).isEqualTo(TossSubscriptionChargeTransactionService.ClaimOutcome.REVIEW_REQUIRED);
        assertThat(transaction.getStatus()).isEqualTo(PaymentTransactionStatus.REVIEW_REQUIRED);
        verify(subscriptionRepository).existsByUserIdAndStatusIn(any(), any());
    }

    @Test
    void foreignProviderOrderIsPreservedWhileCurrentCheckoutIsReviewed() {
        BillingCheckoutSession session = session(BillingCheckoutStatus.AUTHENTICATED);
        PaymentTransaction foreign = transaction(UUID.randomUUID(), BillingProductCode.PRO_SIX_MONTH, 41_400L);
        given(sessionRepository.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));
        given(transactionRepository.findByProviderOrderIdForUpdate(session.getProviderOrderId()))
                .willReturn(Optional.of(foreign));
        given(subscriptionRepository.existsByUserIdAndStatusIn(any(), any())).willReturn(false);

        var result = service.claim(USER_ID, SESSION_ID, session.getCustomerKey());

        assertThat(result.outcome()).isEqualTo(TossSubscriptionChargeTransactionService.ClaimOutcome.REVIEW_REQUIRED);
        assertThat(result.paymentTransactionId()).isNull();
        assertThat(foreign.getStatus()).isEqualTo(PaymentTransactionStatus.CREATED);
        assertThat(session.getStatus()).isEqualTo(BillingCheckoutStatus.REVIEW_REQUIRED);
    }

    @Test
    void paidTransactionIsReturnedEvenWhenCheckoutTtlHasElapsed() {
        BillingCheckoutSession session = BillingCheckoutSession.builder()
                .checkoutSessionId(SESSION_ID).userId(USER_ID).productCode(BillingProductCode.PRO_MONTHLY)
                .flow(BillingFlow.BILLING_AUTH).provider("TOSS").customerKey("customer")
                .providerOrderId("order-" + SESSION_ID).amountKrw(13_800L).currency("KRW")
                .idempotencyKey("key-" + SESSION_ID).status(BillingCheckoutStatus.PAID)
                .expiresAt(LocalDateTime.ofInstant(NOW.minusSeconds(1), ApplicationClockConfig.SEOUL_ZONE))
                .build();
        UUID subscriptionId = UUID.randomUUID();
        PaymentTransaction transaction = PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID()).userId(USER_ID).productCode(BillingProductCode.PRO_MONTHLY)
                .status(PaymentTransactionStatus.PAID).paymentOrigin(PaymentOrigin.PG)
                .amountKrw(13_800L).currency("KRW").idempotencyKey(session.getProviderOrderId())
                .providerOrderId(session.getProviderOrderId()).subscriptionId(subscriptionId)
                .statusChangedAt(LocalDateTime.now()).build();
        given(sessionRepository.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));
        given(transactionRepository.findByProviderOrderIdForUpdate(session.getProviderOrderId()))
                .willReturn(Optional.of(transaction));

        var result = service.claim(USER_ID, SESSION_ID, session.getCustomerKey());

        assertThat(result.outcome()).isEqualTo(TossSubscriptionChargeTransactionService.ClaimOutcome.PAID);
        assertThat(result.subscriptionId()).isEqualTo(subscriptionId);
        assertThat(result.grantedCredits()).isEqualTo(7_000L);
    }

    private BillingCheckoutSession session(BillingCheckoutStatus status) {
        return BillingCheckoutSession.builder()
                .checkoutSessionId(SESSION_ID).userId(USER_ID).productCode(BillingProductCode.PRO_MONTHLY)
                .flow(BillingFlow.BILLING_AUTH).provider("TOSS").customerKey("customer")
                .providerOrderId("order-" + SESSION_ID).amountKrw(13_800L).currency("KRW")
                .idempotencyKey("key-" + SESSION_ID).status(status)
                .expiresAt(LocalDateTime.ofInstant(NOW.plusSeconds(1800), ApplicationClockConfig.SEOUL_ZONE))
                .build();
    }

    private PaymentTransaction transaction(UUID userId, BillingProductCode product, long amount) {
        return PaymentTransaction.builder().paymentTransactionId(UUID.randomUUID()).userId(userId)
                .productCode(product).status(PaymentTransactionStatus.CREATED).paymentOrigin(PaymentOrigin.PG)
                .amountKrw(amount).currency("KRW").idempotencyKey("order-" + SESSION_ID)
                .providerOrderId("order-" + SESSION_ID).statusChangedAt(LocalDateTime.now()).build();
    }
}
