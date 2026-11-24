package com.java.bukae.user.service.subscription;

import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.entity.billing.*;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.billing.*;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.billing.BillingNotificationService;
import com.java.bukae.user.service.payment.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.*;

import java.time.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

class SubscriptionRenewalServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SOURCE_ID = UUID.randomUUID();
    private static final UUID METHOD_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final LocalDateTime D0 = LocalDateTime.of(2026, 7, 23, 9, 0);

    private BillingRenewalAttemptRepository attempts;
    private SubscriptionRepository subscriptions;
    private BillingPaymentMethodRepository methods;
    private PaymentTransactionRepository payments;
    private TossPaymentsClient toss;
    private BillingKeyCipher cipher;
    private AccountLifecycleFence fence;
    private SubscriptionRenewalFinalizationService finalization;
    private BillingNotificationService notifications;
    private SubscriptionRenewalService service;

    @BeforeEach
    void setUp() {
        attempts = mock(BillingRenewalAttemptRepository.class);
        subscriptions = mock(SubscriptionRepository.class);
        methods = mock(BillingPaymentMethodRepository.class);
        payments = mock(PaymentTransactionRepository.class);
        toss = mock(TossPaymentsClient.class);
        cipher = mock(BillingKeyCipher.class);
        fence = mock(AccountLifecycleFence.class);
        finalization = mock(SubscriptionRenewalFinalizationService.class);
        notifications = mock(BillingNotificationService.class);
        service = new SubscriptionRenewalService(
                subscriptions, attempts, methods, payments, toss, cipher, fence,
                new BillingProperties(true, "toss"),
                Clock.fixed(Instant.parse("2026-07-23T00:00:00Z"), ZoneId.of("Asia/Seoul")),
                noOpTransactions(), finalization, notifications);
        given(attempts.findSourceSubscriptionIdByRenewalAttemptId(any())).willReturn(Optional.of(SOURCE_ID));
    }

    @Test
    void discoveryRechecksGiftDeferralUnderTheSourceLock() {
        Subscription source = stubDueCandidate(D0, D0.plusDays(30));

        service.runOnce();

        assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        verify(attempts, never()).save(any(BillingRenewalAttempt.class));
        verifyNoInteractions(methods, toss);
    }

    @Test
    void newAttemptSnapshotsGiftEndAsItsDueDate() {
        Subscription source = stubDueCandidate(D0.minusDays(30), D0);
        given(methods.findActiveByUserIdAndProviderForUpdate(USER_ID, "TOSS"))
                .willReturn(Optional.of(method()));

        service.runOnce();

        ArgumentCaptor<BillingRenewalAttempt> captured = ArgumentCaptor.forClass(BillingRenewalAttempt.class);
        verify(attempts).save(captured.capture());
        BillingRenewalAttempt attempt = captured.getValue();
        assertThat(attempt.getOriginalDueAt()).isEqualTo(D0);
        assertThat(attempt.getLogicalRenewalKey()).contains(D0.toString());
        assertThat(attempt.getRenewalAmountKrw()).isEqualTo(source.getTotalPriceKrw());
        assertThat(source.getServiceEndAt()).isEqualTo(D0.minusDays(30));
    }

    @Test
    void staleProcessingReconcilesSameOrderWithoutNewCharge() {
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PROCESSING);
        stubStaleClaim(attempt);
        given(toss.getPaymentByOrderId(attempt.getProviderOrderId())).willReturn(done(attempt));
        given(finalization.finalizeSuccess(any(), any())).willReturn(
                new SubscriptionRenewalFinalizationService.FinalizationResult(true, UUID.randomUUID()));

        var result = service.recoverStaleAttempt(ATTEMPT_ID, D0.minusMinutes(10));

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.PAID);
        verify(toss).getPaymentByOrderId(attempt.getProviderOrderId());
        verify(toss, never()).chargeBilling(anyString(), anyString(), anyString(), anyString(), anyLong());
        verifyNoInteractions(notifications);
    }

    @Test
    void idempotentRequestProcessingQueriesSameOrderAndSettlesDoneWithoutNewAttempt() {
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PENDING);
        stubPendingClaim(attempt);
        given(toss.chargeBilling("billing-key", "customer", attempt.getProviderOrderId(),
                "Bukae Pro 월간", 15_900L)).willThrow(new TossPaymentFailure(
                TossPaymentFailure.Category.TEMPORARY, "IDEMPOTENT_REQUEST_PROCESSING", 409));
        given(toss.getPaymentByOrderId(attempt.getProviderOrderId())).willReturn(done(attempt));
        given(finalization.finalizeSuccess(any(), any())).willReturn(
                new SubscriptionRenewalFinalizationService.FinalizationResult(true, UUID.randomUUID()));

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.PAID);
        verify(toss).getPaymentByOrderId(attempt.getProviderOrderId());
        verify(attempts, never()).save(any(BillingRenewalAttempt.class));
        verifyNoInteractions(notifications);
    }

    @Test
    void temporaryChargeAndUncertainLookupKeepSameOrderInReviewWithoutRetryAttempt() {
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PENDING);
        Subscription source = stubPendingClaim(attempt);
        PaymentTransaction transaction = payments.findByProviderOrderIdForUpdate(
                attempt.getProviderOrderId()).orElseThrow();
        given(toss.chargeBilling(anyString(), anyString(), eq(attempt.getProviderOrderId()), anyString(), anyLong()))
                .willThrow(new TossPaymentFailure(TossPaymentFailure.Category.TEMPORARY, "HTTP_500", 500));
        given(toss.getPaymentByOrderId(attempt.getProviderOrderId()))
                .willThrow(new TossPaymentFailure(TossPaymentFailure.Category.UNKNOWN, "NETWORK_TIMEOUT", 0));

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.REVIEW_REQUIRED);
        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.REVIEW_REQUIRED);
        assertThat(transaction.getStatus()).isEqualTo(PaymentTransactionStatus.REVIEW_REQUIRED);
        assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(methods.findByIdForUpdate(METHOD_ID).orElseThrow().isActive()).isTrue();
        verify(attempts, never()).save(any(BillingRenewalAttempt.class));
        verifyNoInteractions(notifications);
    }

    @Test
    void permanentChargeFailureNotifiesOnceAfterTerminalTransition() {
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PENDING);
        Subscription source = stubPendingClaim(attempt);
        given(toss.chargeBilling(anyString(), anyString(), eq(attempt.getProviderOrderId()), anyString(), anyLong()))
                .willThrow(new TossPaymentFailure(TossPaymentFailure.Category.PERMANENT, "CARD_REJECTED", 400));

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.FAILED);
        verify(notifications).renewalFailed(source, ATTEMPT_ID, "CARD_REJECTED");
    }

    @Test
    void partialCancellationIsAmbiguousAndDoesNotEndSubscription() {
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PROCESSING);
        Subscription source = stubStaleClaim(attempt);
        given(toss.getPaymentByOrderId(attempt.getProviderOrderId())).willReturn(
                new TossPaymentResponse("payment-key", attempt.getProviderOrderId(), "PARTIAL_CANCELED",
                        15_900L, "KRW", "2026-07-23T09:00:00+09:00", null));

        var result = service.recoverStaleAttempt(ATTEMPT_ID, D0.minusMinutes(10));

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.REVIEW_REQUIRED);
        assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.REVIEW_REQUIRED);
        verifyNoInteractions(finalization);
    }

    @Test
    void succeededAttemptCannotBeOverwrittenByReview() {
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PROCESSING);
        UUID transactionId = UUID.randomUUID();
        attempt.markSucceeded(transactionId);

        attempt.markReviewRequired("REVIEW", "late-provider-response");

        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.SUCCEEDED);
        assertThat(attempt.getPaymentTransactionId()).isEqualTo(transactionId);
    }

    private Subscription stubStaleClaim(BillingRenewalAttempt attempt) {
        Subscription source = Subscription.builder().subscriptionId(SOURCE_ID).userId(USER_ID)
                .productCode(ProductCode.PRO_MONTHLY).status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(D0.minusMonths(1)).serviceEndAt(D0).totalPriceKrw(15_900L)
                .termMonths(1).policyVersion("unlimited-v1").build();
        PaymentTransaction transaction = PaymentTransaction.builder().paymentTransactionId(UUID.randomUUID())
                .userId(USER_ID).productCode(BillingProductCode.PRO_MONTHLY)
                .status(PaymentTransactionStatus.CREATED).paymentOrigin(PaymentOrigin.PG)
                .amountKrw(15_900L).currency("KRW").idempotencyKey(attempt.getProviderOrderId())
                .providerOrderId(attempt.getProviderOrderId()).statusChangedAt(D0).build();
        given(attempts.findByIdForUpdate(ATTEMPT_ID)).willReturn(Optional.of(attempt));
        given(subscriptions.findUserIdBySubscriptionId(SOURCE_ID)).willReturn(Optional.of(USER_ID));
        given(subscriptions.findByIdForUpdate(SOURCE_ID)).willReturn(Optional.of(source));
        given(methods.findByIdForUpdate(METHOD_ID)).willReturn(Optional.of(method()));
        given(payments.findByProviderOrderIdForUpdate(attempt.getProviderOrderId()))
                .willReturn(Optional.of(transaction));
        return source;
    }

    private Subscription stubDueCandidate(LocalDateTime paidEnd, LocalDateTime giftEnd) {
        Subscription source = Subscription.builder().subscriptionId(SOURCE_ID).userId(USER_ID)
                .productCode(ProductCode.PRO_MONTHLY).status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(paidEnd.minusMonths(1)).serviceEndAt(paidEnd).totalPriceKrw(15_900L)
                .termMonths(1).policyVersion("unlimited-v1").build();
        source.deferRenewalUntil(giftEnd);
        SubscriptionRepository.RenewalCandidate candidate = mock(SubscriptionRepository.RenewalCandidate.class);
        given(candidate.getSubscriptionId()).willReturn(SOURCE_ID);
        given(subscriptions.findDueRenewalCandidates(eq(D0), anyInt())).willReturn(List.of(candidate));
        given(subscriptions.findUserIdBySubscriptionId(SOURCE_ID)).willReturn(Optional.of(USER_ID));
        given(subscriptions.findByIdForUpdate(SOURCE_ID)).willReturn(Optional.of(source));
        return source;
    }

    private Subscription stubPendingClaim(BillingRenewalAttempt attempt) {
        Subscription source = Subscription.builder().subscriptionId(SOURCE_ID).userId(USER_ID)
                .productCode(ProductCode.PRO_MONTHLY).status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(D0.minusMonths(1)).serviceEndAt(D0).totalPriceKrw(15_900L)
                .termMonths(1).policyVersion("unlimited-v1").build();
        PaymentTransaction transaction = PaymentTransaction.builder().paymentTransactionId(UUID.randomUUID())
                .userId(USER_ID).productCode(BillingProductCode.PRO_MONTHLY)
                .status(PaymentTransactionStatus.CREATED).paymentOrigin(PaymentOrigin.PG)
                .amountKrw(15_900L).currency("KRW").idempotencyKey(attempt.getProviderOrderId())
                .providerOrderId(attempt.getProviderOrderId()).statusChangedAt(D0).build();
        BillingPaymentMethod method = method();
        given(attempts.findByIdForUpdate(ATTEMPT_ID)).willReturn(Optional.of(attempt));
        given(subscriptions.findUserIdBySubscriptionId(SOURCE_ID)).willReturn(Optional.of(USER_ID));
        given(subscriptions.findByIdForUpdate(SOURCE_ID)).willReturn(Optional.of(source));
        given(payments.findByProviderOrderIdForUpdate(attempt.getProviderOrderId()))
                .willReturn(Optional.of(transaction));
        given(methods.findByIdForUpdate(METHOD_ID)).willReturn(Optional.of(method));
        given(cipher.decrypt("v1:cipher")).willReturn("billing-key");
        return source;
    }

    private BillingRenewalAttempt attempt(BillingRenewalAttemptStatus status) {
        return BillingRenewalAttempt.builder().renewalAttemptId(ATTEMPT_ID)
                .sourceSubscriptionId(SOURCE_ID).paymentMethodId(METHOD_ID)
                .logicalRenewalKey("renewal:" + SOURCE_ID).attemptNumber(0)
                .providerOrderId("renewal-order-" + ATTEMPT_ID).originalDueAt(D0).status(status)
                .renewalAmountKrw(15_900L).renewalTermMonths(1).renewalPolicyVersion("unlimited-v1").build();
    }

    private BillingPaymentMethod method() {
        return BillingPaymentMethod.builder().paymentMethodId(METHOD_ID).userId(USER_ID)
                .provider("TOSS").customerKey("customer").billingKeyCiphertext("v1:cipher")
                .encryptionKeyVersion(1).status("ACTIVE").active(true).registeredAt(D0.minusDays(1)).build();
    }

    private TossPaymentResponse done(BillingRenewalAttempt attempt) {
        return new TossPaymentResponse("payment-key", attempt.getProviderOrderId(), "DONE", 15_900L,
                "KRW", "2026-07-23T09:00:00+09:00", new TossPaymentResponse.Receipt(null));
    }

    private static PlatformTransactionManager noOpTransactions() {
        return new PlatformTransactionManager() {
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new org.springframework.transaction.support.DefaultTransactionStatus(
                        null, true, true, false, false, null);
            }
            public void commit(TransactionStatus status) { }
            public void rollback(TransactionStatus status) { }
        };
    }
}
