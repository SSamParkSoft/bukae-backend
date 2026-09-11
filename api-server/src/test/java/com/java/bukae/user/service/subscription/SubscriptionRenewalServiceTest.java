package com.java.bukae.user.service.subscription;

import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.BillingRenewalAttempt;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.payment.BillingKeyCipher;
import com.java.bukae.user.service.payment.TossPaymentFailure;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class SubscriptionRenewalServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SOURCE_ID = UUID.randomUUID();
    private static final UUID METHOD_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-07-23T00:00:00Z");
    private static final LocalDateTime D0 = LocalDateTime.of(2026, 7, 23, 9, 0);

    private BillingRenewalAttemptRepository attempts;
    private SubscriptionRepository subscriptions;
    private SubscriptionPeriodRepository periods;
    private BillingPaymentMethodRepository methods;
    private PaymentTransactionRepository payments;
    private CreditLedgerService ledger;
    private TossPaymentsClient toss;
    private BillingKeyCipher cipher;
    private AccountLifecycleFence fence;
    private SubscriptionRenewalService service;

    @BeforeEach
    void setUp() {
        attempts = mock(BillingRenewalAttemptRepository.class);
        subscriptions = mock(SubscriptionRepository.class);
        periods = mock(SubscriptionPeriodRepository.class);
        methods = mock(BillingPaymentMethodRepository.class);
        payments = mock(PaymentTransactionRepository.class);
        ledger = mock(CreditLedgerService.class);
        toss = mock(TossPaymentsClient.class);
        cipher = mock(BillingKeyCipher.class);
        fence = mock(AccountLifecycleFence.class);
        service = new SubscriptionRenewalService(
                subscriptions, periods, attempts, methods, payments, ledger,
                new CreditPolicyCatalogV1(), toss, cipher, fence,
                new BillingProperties(true, "toss"),
                Clock.fixed(NOW, ZoneId.of("Asia/Seoul")), noOpTransactions());
        given(attempts.findSourceSubscriptionIdByRenewalAttemptId(any()))
                .willReturn(Optional.of(SOURCE_ID));
    }

    @Test
    void d0TemporaryFailure_schedulesExactlyOneD1WithoutGrant() {
        Subscription source = source();
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PENDING, 0);
        BillingPaymentMethod method = method();
        PaymentTransaction transaction = transaction(attempt.getProviderOrderId());
        given(attempts.findByIdForUpdate(ATTEMPT_ID)).willReturn(Optional.of(attempt));
        given(subscriptions.findUserIdBySubscriptionId(SOURCE_ID)).willReturn(Optional.of(USER_ID));
        given(subscriptions.findByIdForUpdate(SOURCE_ID)).willReturn(Optional.of(source));
        given(methods.findByIdForUpdate(METHOD_ID)).willReturn(Optional.of(method));
        given(cipher.decrypt(method.getBillingKeyCiphertext())).willReturn("billing-key");
        given(payments.findByProviderOrderIdForUpdate(attempt.getProviderOrderId()))
                .willReturn(Optional.empty(), Optional.of(transaction));
        given(payments.findByIdempotencyKeyForUpdate(attempt.getProviderOrderId())).willReturn(Optional.empty());
        given(payments.save(any(PaymentTransaction.class))).willReturn(transaction);
        given(attempts.findByLogicalRenewalKeyAndAttemptNumber(attempt.getLogicalRenewalKey(), 1))
                .willReturn(Optional.empty());
        given(attempts.save(any(BillingRenewalAttempt.class))).willAnswer(invocation -> invocation.getArgument(0));
        TossPaymentFailure failure = new TossPaymentFailure(
                TossPaymentFailure.Category.TEMPORARY, "REJECT_CARD_PAYMENT", 402);
        given(toss.chargeBilling("billing-key", method.getCustomerKey(), attempt.getProviderOrderId(),
                "Bukae Pro 월간", 15_900L)).willThrow(failure);

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.RETRY_SCHEDULED);
        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.FAILED);
        assertThat(attempt.getRetryAt()).isEqualTo(D0.plusDays(1));
        assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(method.isActive()).isTrue();
        verify(ledger, never()).grantPlan(any(), any(), anyInt(), any(), any(Long.class), any(), any());
        verify(toss, never()).getPaymentByOrderId(anyString());
    }

    @Test
    void disabledBilling_doesNotDiscoverOrClaimRenewals() {
        SubscriptionRenewalService disabled = new SubscriptionRenewalService(
                subscriptions, periods, attempts, methods, payments, ledger,
                new CreditPolicyCatalogV1(), toss, cipher, fence,
                new BillingProperties(false, "disabled"),
                Clock.fixed(NOW, ZoneId.of("Asia/Seoul")), noOpTransactions());

        assertThat(disabled.runOnce()).isZero();
        verify(subscriptions, never()).findDueRenewalCandidates(any(), anyInt());
        verify(toss, never()).chargeBilling(anyString(), anyString(), anyString(), anyString(), any(Long.class));
    }

    @Test
    void d0PermanentFailure_disablesMethodAndEndsTermWithoutRetry() {
        Subscription source = source();
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PENDING, 0);
        BillingPaymentMethod method = method();
        PaymentTransaction transaction = transaction(attempt.getProviderOrderId());
        stubClaim(source, attempt, method, transaction);
        given(toss.chargeBilling(anyString(), anyString(), anyString(), anyString(), any(Long.class)))
                .willThrow(new TossPaymentFailure(TossPaymentFailure.Category.PERMANENT, "REJECT_CARD_EXPIRED", 400));

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.FAILED);
        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.FAILED);
        assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ENDED);
        assertThat(method.isActive()).isFalse();
        verify(attempts, never()).save(any(BillingRenewalAttempt.class));
    }

    @Test
    void terminalFailureWithForeignOrder_isReviewOnlyAndCannotEndSource() {
        Subscription source = source();
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PENDING, 0);
        BillingPaymentMethod method = method();
        PaymentTransaction transaction = transaction(attempt.getProviderOrderId());
        stubClaim(source, attempt, method, transaction);
        given(toss.chargeBilling(anyString(), anyString(), anyString(), anyString(), any(Long.class)))
                .willReturn(new TossPaymentResponse("foreign-payment", "foreign-order", "FAILED",
                        15_900L, "KRW", null, null));

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.REVIEW_REQUIRED);
        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.REVIEW_REQUIRED);
        assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(method.isActive()).isTrue();
        assertThat(transaction.getStatus()).isEqualTo(PaymentTransactionStatus.REVIEW_REQUIRED);
    }

    @Test
    void d0Success_createsAnchoredReplacementAndGrantsFirstPeriod() {
        Subscription source = source();
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PENDING, 0);
        BillingPaymentMethod method = method();
        PaymentTransaction transaction = transaction(attempt.getProviderOrderId());
        stubClaim(source, attempt, method, transaction);
        List<Subscription> saved = new java.util.ArrayList<>();
        given(subscriptions.save(any(Subscription.class))).willAnswer(invocation -> {
            Subscription value = invocation.getArgument(0);
            saved.add(value);
            return value;
        });
        SubscriptionPeriod first = SubscriptionPeriod.builder()
                .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(UUID.randomUUID()).userId(USER_ID)
                .periodIndex(1).periodStartAt(D0).periodEndAt(D0.plusMonths(1))
                .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(7_000L).refundAmountKrw(15_900L).build();
        given(periods.saveAll(any())).willReturn(List.of(first));
        given(ledger.grantPlan(any(), any(), anyInt(), any(), any(Long.class), any(), any())).willReturn(mock(CreditEvent.class));
        given(toss.chargeBilling("billing-key", method.getCustomerKey(), attempt.getProviderOrderId(),
                "Bukae Pro 월간", 15_900L)).willReturn(
                new TossPaymentResponse("payment-key", attempt.getProviderOrderId(), "DONE", 15_900L,
                        "KRW", "2026-07-23T10:30:00+09:00", null));

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.PAID);
        assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ENDED);
        assertThat(saved).hasSize(1);
        assertThat(saved.getFirst().getServiceStartAt()).isEqualTo(D0);
        assertThat(saved.getFirst().getServiceEndAt()).isEqualTo(D0.plusMonths(1));
        assertThat(first.getStatus()).isEqualTo(SubscriptionPeriodStatus.GRANTED);
        verify(ledger).grantPlan(any(), any(), anyInt(), any(), any(Long.class), any(), any());
    }

    @Test
    void d1Failure_endsTermWithoutSecondRetryOrCredit() {
        Subscription source = source();
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PENDING, 1);
        BillingPaymentMethod method = method();
        PaymentTransaction transaction = transaction(attempt.getProviderOrderId());
        stubClaim(source, attempt, method, transaction);
        given(toss.chargeBilling(anyString(), anyString(), anyString(), anyString(), any(Long.class)))
                .willThrow(new TossPaymentFailure(TossPaymentFailure.Category.TEMPORARY, "RATE_LIMIT", 429));

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.FAILED);
        assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ENDED);
        assertThat(method.isActive()).isFalse();
        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.FAILED);
        verify(ledger, never()).grantPlan(any(), any(), anyInt(), any(), any(Long.class), any(), any());
        verify(attempts, never()).save(any(BillingRenewalAttempt.class));
    }

    @Test
    void unknownFailure_queriesSameOrderOnlyAndMarksReview() {
        Subscription source = source();
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PENDING, 0);
        BillingPaymentMethod method = method();
        PaymentTransaction transaction = transaction(attempt.getProviderOrderId());
        stubClaim(source, attempt, method, transaction);
        given(toss.chargeBilling(anyString(), anyString(), anyString(), anyString(), any(Long.class)))
                .willThrow(new TossPaymentFailure(TossPaymentFailure.Category.UNKNOWN, "NETWORK_TIMEOUT", 0));
        given(toss.getPaymentByOrderId(attempt.getProviderOrderId()))
                .willThrow(new TossPaymentFailure(TossPaymentFailure.Category.UNKNOWN, "NETWORK_TIMEOUT", 0));

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.REVIEW_REQUIRED);
        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.REVIEW_REQUIRED);
        assertThat(transaction.getStatus()).isEqualTo(PaymentTransactionStatus.REVIEW_REQUIRED);
        verify(toss).getPaymentByOrderId(attempt.getProviderOrderId());
        verify(toss).chargeBilling(anyString(), anyString(), anyString(), anyString(), any(Long.class));
        verify(toss, org.mockito.Mockito.times(1))
                .getPaymentByOrderId(attempt.getProviderOrderId());
    }

    @Test
    void staleProcessing_reconcilesSameOrderWithoutNewCharge() {
        Subscription source = source();
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PROCESSING, 0);
        PaymentTransaction transaction = transaction(attempt.getProviderOrderId());
        given(attempts.findByIdForUpdate(ATTEMPT_ID)).willReturn(Optional.of(attempt));
        given(subscriptions.findUserIdBySubscriptionId(SOURCE_ID)).willReturn(Optional.of(USER_ID));
        given(subscriptions.findByIdForUpdate(SOURCE_ID)).willReturn(Optional.of(source));
        given(methods.findByIdForUpdate(METHOD_ID)).willReturn(Optional.of(method()));
        given(payments.findByProviderOrderIdForUpdate(attempt.getProviderOrderId())).willReturn(Optional.of(transaction));
        given(toss.getPaymentByOrderId(attempt.getProviderOrderId())).willReturn(
                new TossPaymentResponse("payment-key", attempt.getProviderOrderId(), "DONE", 15_900L,
                        "KRW", "2026-07-23T09:00:00+09:00", new TossPaymentResponse.Receipt(null)));
        given(subscriptions.save(any(Subscription.class))).willAnswer(invocation -> invocation.getArgument(0));
        SubscriptionPeriod first = SubscriptionPeriod.builder()
                .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(UUID.randomUUID()).userId(USER_ID)
                .periodIndex(1).periodStartAt(D0).periodEndAt(D0.plusMonths(1))
                .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(7_000L).refundAmountKrw(15_900L).build();
        given(periods.saveAll(any())).willReturn(List.of(first));
        given(ledger.grantPlan(any(), any(), anyInt(), any(), any(Long.class), any(), any())).willReturn(mock(CreditEvent.class));

        var result = service.recoverStaleAttempt(ATTEMPT_ID, D0.minusMinutes(10));

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.PAID);
        verify(toss).getPaymentByOrderId(attempt.getProviderOrderId());
        verify(toss, never()).chargeBilling(anyString(), anyString(), anyString(), anyString(), any(Long.class));
        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.SUCCEEDED);
    }

    @Test
    void partialCancellation_isAmbiguousAndDoesNotEndSubscription() {
        Subscription source = source();
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PROCESSING, 0);
        PaymentTransaction transaction = transaction(attempt.getProviderOrderId());
        BillingPaymentMethod method = method();
        given(attempts.findByIdForUpdate(ATTEMPT_ID)).willReturn(Optional.of(attempt));
        given(subscriptions.findUserIdBySubscriptionId(SOURCE_ID)).willReturn(Optional.of(USER_ID));
        given(subscriptions.findByIdForUpdate(SOURCE_ID)).willReturn(Optional.of(source));
        given(methods.findByIdForUpdate(METHOD_ID)).willReturn(Optional.of(method));
        given(payments.findByProviderOrderIdForUpdate(attempt.getProviderOrderId())).willReturn(Optional.of(transaction));
        given(toss.getPaymentByOrderId(attempt.getProviderOrderId())).willReturn(
                new TossPaymentResponse("payment-key", attempt.getProviderOrderId(), "PARTIAL_CANCELED", 15_900L,
                        "KRW", "2026-07-23T09:00:00+09:00", null));

        var result = service.recoverStaleAttempt(ATTEMPT_ID, D0.minusMinutes(10));

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.REVIEW_REQUIRED);
        assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(method.isActive()).isTrue();
        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.REVIEW_REQUIRED);
    }

    @Test
    void succeededAttempt_cannotBeOverwrittenByReview() {
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PROCESSING, 0);
        UUID transactionId = UUID.randomUUID();
        attempt.markSucceeded(transactionId);

        attempt.markReviewRequired("REVIEW", "late-provider-response");

        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.SUCCEEDED);
        assertThat(attempt.getPaymentTransactionId()).isEqualTo(transactionId);
    }

    @Test
    void failedAttempt_cannotBeOverwrittenByReview() {
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PROCESSING, 0);
        attempt.markFailed("PERMANENT", "declined", null);

        attempt.markReviewRequired("REVIEW", "late-provider-response");

        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.FAILED);
        assertThat(attempt.getFailureCode()).isEqualTo("declined");
    }

    @Test
    void doneWithoutProviderApprovalTimestamp_isNotSettled() {
        Subscription source = source();
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PENDING, 0);
        BillingPaymentMethod method = method();
        PaymentTransaction transaction = transaction(attempt.getProviderOrderId());
        stubClaim(source, attempt, method, transaction);
        given(toss.chargeBilling(anyString(), anyString(), anyString(), anyString(), any(Long.class)))
                .willReturn(new TossPaymentResponse("payment-key", attempt.getProviderOrderId(), "DONE",
                        15_900L, "KRW", null, null));

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.REVIEW_REQUIRED);
        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.REVIEW_REQUIRED);
        assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        verify(ledger, never()).grantPlan(any(), any(), anyInt(), any(), any(Long.class), any(), any());
    }

    @Test
    void paidTransaction_reconcilesOpenAttemptWithoutProviderCall() {
        Subscription source = source();
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PENDING, 0);
        PaymentTransaction paid = transaction(attempt.getProviderOrderId());
        paid.markPaidForSubscription(UUID.randomUUID(), D0);
        given(attempts.findByIdForUpdate(ATTEMPT_ID)).willReturn(Optional.of(attempt));
        given(subscriptions.findUserIdBySubscriptionId(SOURCE_ID)).willReturn(Optional.of(USER_ID));
        given(subscriptions.findByIdForUpdate(SOURCE_ID)).willReturn(Optional.of(source));
        given(payments.findByProviderOrderIdForUpdate(attempt.getProviderOrderId()))
                .willReturn(Optional.of(paid));

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.PAID);
        assertThat(attempt.getStatus()).isEqualTo(BillingRenewalAttemptStatus.SUCCEEDED);
        assertThat(attempt.getPaymentTransactionId()).isEqualTo(paid.getPaymentTransactionId());
        verify(toss, never()).chargeBilling(anyString(), anyString(), anyString(), anyString(), any(Long.class));
        verify(toss, never()).getPaymentByOrderId(anyString());
    }

    @Test
    void d1Success_startsAtOriginalD0Anchor() {
        Subscription source = source();
        BillingRenewalAttempt attempt = attempt(BillingRenewalAttemptStatus.PENDING, 1);
        BillingPaymentMethod method = method();
        PaymentTransaction transaction = transaction(attempt.getProviderOrderId());
        stubClaim(source, attempt, method, transaction);
        List<Subscription> saved = new java.util.ArrayList<>();
        given(subscriptions.save(any(Subscription.class))).willAnswer(invocation -> {
            Subscription value = invocation.getArgument(0);
            saved.add(value);
            return value;
        });
        SubscriptionPeriod first = SubscriptionPeriod.builder()
                .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(UUID.randomUUID()).userId(USER_ID)
                .periodIndex(1).periodStartAt(D0).periodEndAt(D0.plusMonths(1))
                .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(7_000L)
                .refundAmountKrw(15_900L).build();
        given(periods.saveAll(any())).willReturn(List.of(first));
        given(ledger.grantPlan(any(), any(), anyInt(), any(), any(Long.class), any(), any()))
                .willReturn(mock(CreditEvent.class));
        given(toss.chargeBilling("billing-key", method.getCustomerKey(), attempt.getProviderOrderId(),
                "Bukae Pro 월간", 15_900L)).willReturn(new TossPaymentResponse(
                "payment-key", attempt.getProviderOrderId(), "DONE", 15_900L, "KRW",
                "2026-07-24T10:30:00+09:00", null));

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.PAID);
        assertThat(saved).singleElement().satisfies(replacement -> {
            assertThat(replacement.getServiceStartAt()).isEqualTo(D0);
            assertThat(replacement.getServiceEndAt()).isEqualTo(D0.plusMonths(1));
        });
    }

    @Test
    void d1SixMonthSuccess_createsSixPeriodsAndGrantsOnlyFirst() {
        Subscription source = Subscription.builder().subscriptionId(SOURCE_ID).userId(USER_ID)
                .productCode(ProductCode.PRO_SIX_MONTH).status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(D0.minusMonths(6)).serviceEndAt(D0)
                .totalPriceKrw(59_400L).monthlyCredits(7_000L).termMonths(6).periodCount(6)
                .refundPerPeriodKrw(9_900L).policyVersion("v1").build();
        BillingRenewalAttempt attempt = BillingRenewalAttempt.builder().renewalAttemptId(ATTEMPT_ID)
                .sourceSubscriptionId(SOURCE_ID).paymentMethodId(METHOD_ID)
                .logicalRenewalKey("renewal:" + SOURCE_ID + ":" + D0 + ":PRO_SIX_MONTH")
                .attemptNumber(1).providerOrderId("renewal-order-" + ATTEMPT_ID)
                .originalDueAt(D0).retryAt(D0.minusMinutes(1)).status(BillingRenewalAttemptStatus.PENDING)
                .renewalAmountKrw(59_400L).renewalMonthlyCredits(7_000L).renewalTermMonths(6)
                .renewalPeriodCount(6).renewalRefundPerPeriodKrw(9_900L).renewalPolicyVersion("v1").build();
        BillingPaymentMethod method = method();
        PaymentTransaction transaction = PaymentTransaction.builder().paymentTransactionId(UUID.randomUUID())
                .userId(USER_ID).productCode(BillingProductCode.PRO_SIX_MONTH).status(PaymentTransactionStatus.CREATED)
                .paymentOrigin(PaymentOrigin.PG).amountKrw(59_400L).currency("KRW")
                .idempotencyKey(attempt.getProviderOrderId()).providerOrderId(attempt.getProviderOrderId())
                .statusChangedAt(D0).build();
        stubClaim(source, attempt, method, transaction);
        given(subscriptions.save(any(Subscription.class))).willAnswer(invocation -> invocation.getArgument(0));
        List<SubscriptionPeriod> sixPeriods = new java.util.ArrayList<>();
        for (int index = 1; index <= 6; index++) {
            sixPeriods.add(SubscriptionPeriod.builder().subscriptionPeriodId(UUID.randomUUID())
                    .subscriptionId(UUID.randomUUID()).userId(USER_ID).periodIndex(index)
                    .periodStartAt(D0.plusMonths(index - 1L)).periodEndAt(D0.plusMonths(index))
                    .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(7_000L)
                    .refundAmountKrw(9_900L).build());
        }
        given(periods.saveAll(any())).willReturn(sixPeriods);
        given(ledger.grantPlan(any(), any(), anyInt(), any(), any(Long.class), any(), any()))
                .willReturn(mock(CreditEvent.class));
        given(toss.chargeBilling("billing-key", method.getCustomerKey(), attempt.getProviderOrderId(),
                "Bukae Pro 6개월", 59_400L)).willReturn(new TossPaymentResponse(
                "payment-key", attempt.getProviderOrderId(), "DONE", 59_400L, "KRW",
                "2026-07-24T10:30:00+09:00", null));

        var result = service.processAttempt(ATTEMPT_ID);

        assertThat(result.outcome()).isEqualTo(SubscriptionRenewalService.Outcome.PAID);
        assertThat(sixPeriods).hasSize(6);
        assertThat(sixPeriods.getFirst().getStatus()).isEqualTo(SubscriptionPeriodStatus.GRANTED);
        assertThat(sixPeriods.subList(1, 6)).allSatisfy(period ->
                assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.SCHEDULED));
        verify(ledger).grantPlan(any(), any(), anyInt(), any(), any(Long.class), any(), any());
    }

    private void stubClaim(Subscription source, BillingRenewalAttempt attempt,
                           BillingPaymentMethod method, PaymentTransaction transaction) {
        given(attempts.findByIdForUpdate(ATTEMPT_ID)).willReturn(Optional.of(attempt));
        given(subscriptions.findUserIdBySubscriptionId(SOURCE_ID)).willReturn(Optional.of(USER_ID));
        given(subscriptions.findByIdForUpdate(SOURCE_ID)).willReturn(Optional.of(source));
        given(methods.findByIdForUpdate(METHOD_ID)).willReturn(Optional.of(method));
        given(cipher.decrypt(method.getBillingKeyCiphertext())).willReturn("billing-key");
        given(payments.findByProviderOrderIdForUpdate(attempt.getProviderOrderId()))
                .willReturn(Optional.empty(), Optional.of(transaction));
        given(payments.findByIdempotencyKeyForUpdate(attempt.getProviderOrderId())).willReturn(Optional.empty());
        given(payments.save(any(PaymentTransaction.class))).willReturn(transaction);
    }

    private Subscription source() {
        return Subscription.builder().subscriptionId(SOURCE_ID).userId(USER_ID)
                .productCode(ProductCode.PRO_MONTHLY).status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(D0.minusMonths(1)).serviceEndAt(D0)
                .totalPriceKrw(15_900L).monthlyCredits(7_000L).termMonths(1).periodCount(1)
                .refundPerPeriodKrw(15_900L).policyVersion("v1").build();
    }

    private BillingRenewalAttempt attempt(BillingRenewalAttemptStatus status, int attemptNumber) {
        return BillingRenewalAttempt.builder().renewalAttemptId(ATTEMPT_ID)
                .sourceSubscriptionId(SOURCE_ID).paymentMethodId(METHOD_ID)
                .logicalRenewalKey("renewal:" + SOURCE_ID + ":" + D0 + ":PRO_MONTHLY")
                .attemptNumber(attemptNumber).providerOrderId("renewal-order-" + ATTEMPT_ID)
                .originalDueAt(D0).retryAt(attemptNumber == 1 ? D0.minusMinutes(1) : null)
                .status(status).renewalAmountKrw(15_900L).renewalMonthlyCredits(7_000L)
                .renewalTermMonths(1).renewalPeriodCount(1).renewalRefundPerPeriodKrw(15_900L)
                .renewalPolicyVersion("v1").build();
    }

    private BillingPaymentMethod method() {
        return BillingPaymentMethod.builder().paymentMethodId(METHOD_ID).userId(USER_ID)
                .provider("TOSS").customerKey("customer-" + USER_ID).billingKeyCiphertext("v1:cipher")
                .encryptionKeyVersion(1).status("ACTIVE").active(true).registeredAt(D0.minusDays(1)).build();
    }

    private PaymentTransaction transaction(String orderId) {
        return PaymentTransaction.builder().paymentTransactionId(UUID.randomUUID()).userId(USER_ID)
                .productCode(BillingProductCode.PRO_MONTHLY).status(PaymentTransactionStatus.CREATED)
                .paymentOrigin(PaymentOrigin.PG).amountKrw(15_900L).currency("KRW")
                .idempotencyKey(orderId).providerOrderId(orderId).statusChangedAt(D0).build();
    }

    private static PlatformTransactionManager noOpTransactions() {
        return new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new org.springframework.transaction.support.DefaultTransactionStatus(
                        null, true, true, false, false, null);
            }

            @Override
            public void commit(TransactionStatus status) {
            }

            @Override
            public void rollback(TransactionStatus status) {
            }
        };
    }
}
