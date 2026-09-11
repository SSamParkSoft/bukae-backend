package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.CreditLedgerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class TossSubscriptionSettlementTransactionServiceTest {
    private static final UUID USER_ID = UUID.fromString("6e9d7e31-4fd0-4d77-bf20-9f22d11fd9e7");
    private static final UUID SESSION_ID = UUID.fromString("8f2a1fc6-6db0-45fd-82b5-688478d01a48");
    private static final Instant APPROVED_AT = Instant.parse("2026-07-23T00:00:00Z");

    private BillingCheckoutSessionRepository sessions;
    private PaymentTransactionRepository transactions;
    private SubscriptionRepository subscriptions;
    private SubscriptionPeriodRepository periods;
    private CreditLedgerService ledger;
    private AccountLifecycleFence fence;
    private TossSubscriptionSettlementTransactionService service;

    @BeforeEach
    void setUp() {
        sessions = mock(BillingCheckoutSessionRepository.class);
        transactions = mock(PaymentTransactionRepository.class);
        subscriptions = mock(SubscriptionRepository.class);
        periods = mock(SubscriptionPeriodRepository.class);
        ledger = mock(CreditLedgerService.class);
        fence = mock(AccountLifecycleFence.class);
        service = new TossSubscriptionSettlementTransactionService(
                sessions, transactions, subscriptions, periods, ledger, new CreditPolicyCatalogV1(), fence,
                Clock.fixed(APPROVED_AT, ApplicationClockConfig.SEOUL_ZONE));
    }

    @ParameterizedTest
    @EnumSource(value = BillingProductCode.class, names = {"PRO_MONTHLY", "PRO_SIX_MONTH"})
    void settlesApprovedPaymentAndGrantsOnlyFirstPeriod(BillingProductCode product) {
        BillingCheckoutSession session = session(product);
        given(sessions.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));
        given(transactions.findByProviderOrderIdForUpdate("order-1")).willReturn(Optional.empty());
        given(transactions.findByIdempotencyKeyForUpdate("order-1")).willReturn(Optional.empty());
        given(transactions.save(any(PaymentTransaction.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(subscriptions.save(any(Subscription.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(periods.saveAll(any())).willAnswer(invocation -> invocation.getArgument(0));

        TossSubscriptionSettlementTransactionService.SettlementResult result = service.settle(
                USER_ID, SESSION_ID, approved(product));

        assertThat(result.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.PAID);
        assertThat(result.grantedCredits()).isEqualTo(7_000L);
        assertThat(session.getStatus()).isEqualTo(BillingCheckoutStatus.PAID);
        var order = inOrder(fence, sessions, transactions);
        order.verify(fence).lockActive(USER_ID);
        order.verify(sessions).findByIdForUpdate(SESSION_ID);
        order.verify(transactions).lockIdempotencyKey("order-1");
        verify(ledger).grantPlan(any(), any(), any(Integer.class), any(), any(Long.class), any(), any());
    }

    @Test
    void paidRetryReturnsExistingEntitlementsWithoutGrantingAgain() {
        BillingCheckoutSession session = session(BillingProductCode.PRO_MONTHLY);
        UUID subscriptionId = UUID.randomUUID();
        PaymentTransaction transaction = transaction(PaymentTransactionStatus.PAID, subscriptionId);
        given(sessions.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));
        given(transactions.findByProviderOrderIdForUpdate("order-1")).willReturn(Optional.of(transaction));

        var result = service.settle(USER_ID, SESSION_ID, approved(BillingProductCode.PRO_MONTHLY));

        assertThat(result.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.PAID);
        assertThat(result.subscriptionId()).isEqualTo(subscriptionId);
        assertThat(result.grantedCredits()).isEqualTo(7_000L);
        verify(ledger, never()).grantPlan(any(), any(), any(Integer.class), any(), any(Long.class), any(), any());
    }

    @Test
    void paidTransactionWithDifferentOwnerOrOrderCannotBeReturnedAsSuccess() {
        BillingCheckoutSession session = session(BillingProductCode.PRO_MONTHLY);
        PaymentTransaction foreign = PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID()).userId(UUID.randomUUID())
                .productCode(BillingProductCode.PRO_MONTHLY).status(PaymentTransactionStatus.PAID)
                .paymentOrigin(com.java.bukae.user.entity.billing.PaymentOrigin.PG)
                .amountKrw(13_800L).currency("KRW").idempotencyKey("order-1")
                .providerOrderId("order-1").subscriptionId(UUID.randomUUID())
                .statusChangedAt(LocalDateTime.ofInstant(APPROVED_AT, ApplicationClockConfig.SEOUL_ZONE)).build();
        given(sessions.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));
        given(transactions.findByProviderOrderIdForUpdate("order-1")).willReturn(Optional.of(foreign));

        var result = service.settle(USER_ID, SESSION_ID, approved(BillingProductCode.PRO_MONTHLY));

        assertThat(result.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.REVIEW_REQUIRED);
        assertThat(result.paymentTransactionId()).isNull();
        assertThat(session.getStatus()).isEqualTo(BillingCheckoutStatus.REVIEW_REQUIRED);
        assertThat(foreign.getStatus()).isEqualTo(PaymentTransactionStatus.PAID);
    }

    @Test
    void mismatchPersistsReviewWithoutCreatingEntitlement() {
        BillingCheckoutSession session = session(BillingProductCode.PRO_MONTHLY);
        given(sessions.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));
        given(transactions.findByProviderOrderIdForUpdate("order-1")).willReturn(Optional.empty());
        given(transactions.findByIdempotencyKeyForUpdate("order-1")).willReturn(Optional.empty());
        given(transactions.save(any(PaymentTransaction.class))).willAnswer(invocation -> invocation.getArgument(0));

        var result = service.settle(USER_ID, SESSION_ID,
                new ApprovedPayment("payment-1", "order-1", 6_900L, "KRW", null, APPROVED_AT));

        assertThat(result.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.REVIEW_REQUIRED);
        assertThat(session.getStatus()).isEqualTo(BillingCheckoutStatus.REVIEW_REQUIRED);
        verify(subscriptions, never()).save(any());
        verify(ledger, never()).grantPlan(any(), any(), any(Integer.class), any(), any(Long.class), any(), any());
    }

    @Test
    void blankPaymentKeyMismatchStillCommitsReviewState() {
        BillingCheckoutSession session = session(BillingProductCode.PRO_MONTHLY);
        given(sessions.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));
        given(transactions.findByProviderOrderIdForUpdate("order-1")).willReturn(Optional.empty());
        given(transactions.findByIdempotencyKeyForUpdate("order-1")).willReturn(Optional.empty());
        given(transactions.save(any(PaymentTransaction.class))).willAnswer(invocation -> invocation.getArgument(0));

        var result = service.settle(USER_ID, SESSION_ID,
                new ApprovedPayment("", "wrong-order", 13_800L, "KRW", null, APPROVED_AT));

        assertThat(result.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.REVIEW_REQUIRED);
        assertThat(session.getStatus()).isEqualTo(BillingCheckoutStatus.REVIEW_REQUIRED);
        assertThat(result.paymentTransactionId()).isNotNull();
    }

    @Test
    void activeSubscriptionIsPreservedAsReview() {
        BillingCheckoutSession session = session(BillingProductCode.PRO_MONTHLY);
        given(sessions.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));
        given(transactions.findByProviderOrderIdForUpdate("order-1")).willReturn(Optional.empty());
        given(transactions.findByIdempotencyKeyForUpdate("order-1")).willReturn(Optional.empty());
        given(transactions.save(any(PaymentTransaction.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(subscriptions.existsByUserIdAndStatusIn(any(), any())).willReturn(true);

        var result = service.settle(USER_ID, SESSION_ID, approved(BillingProductCode.PRO_MONTHLY));

        assertThat(result.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.REVIEW_REQUIRED);
        assertThat(session.getStatus()).isEqualTo(BillingCheckoutStatus.REVIEW_REQUIRED);
        verify(ledger, never()).grantPlan(any(), any(), any(Integer.class), any(), any(Long.class), any(), any());
    }

    private BillingCheckoutSession session(BillingProductCode product) {
        long amount = product == BillingProductCode.PRO_MONTHLY ? 15_900L : 59_400L;
        return BillingCheckoutSession.builder()
                .checkoutSessionId(SESSION_ID).userId(USER_ID).productCode(product)
                .flow(com.java.bukae.user.entity.billing.BillingFlow.BILLING_AUTH).provider("TOSS")
                .customerKey("customer").providerOrderId("order-1").amountKrw(amount).currency("KRW")
                .idempotencyKey("idem").status(BillingCheckoutStatus.CONFIRMING)
                .expiresAt(LocalDateTime.ofInstant(APPROVED_AT.plusSeconds(1800), ApplicationClockConfig.SEOUL_ZONE))
                .build();
    }

    private ApprovedPayment approved(BillingProductCode product) {
        long amount = product == BillingProductCode.PRO_MONTHLY ? 15_900L : 59_400L;
        return new ApprovedPayment("payment-1", "order-1", amount, "KRW",
                "https://receipt.toss.test/payment-1", APPROVED_AT);
    }

    private PaymentTransaction transaction(PaymentTransactionStatus status, UUID subscriptionId) {
        return PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID()).userId(USER_ID).productCode(BillingProductCode.PRO_MONTHLY)
                .status(status).paymentOrigin(com.java.bukae.user.entity.billing.PaymentOrigin.PG)
                .amountKrw(15_900L).currency("KRW").idempotencyKey("order-1")
                .providerOrderId("order-1").subscriptionId(subscriptionId)
                .statusChangedAt(LocalDateTime.ofInstant(APPROVED_AT, ApplicationClockConfig.SEOUL_ZONE)).build();
    }
}
