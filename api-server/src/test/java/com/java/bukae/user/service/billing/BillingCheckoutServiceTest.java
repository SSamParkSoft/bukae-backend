package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.config.TossPaymentsProperties;
import com.java.bukae.user.dto.billing.BillingCheckoutSessionResponse;
import com.java.bukae.user.dto.billing.BillingCheckoutStatusResponse;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.BillingCustomerKeyFactory;
import com.java.bukae.user.service.purchase.TopUpEligibilityService;
import com.java.bukae.user.service.purchase.TopUpPurchaseApplicationService;
import com.java.bukae.user.entity.subscription.Subscription;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class BillingCheckoutServiceTest {

    private static final UUID USER_ID = UUID.fromString("6e9d7e31-4fd0-4d77-bf20-9f22d11fd9e7");
    private static final Instant NOW = Instant.parse("2026-07-22T00:00:00Z");
    private static final String IDEMPOTENCY_KEY = "checkout-key-1";
    private static final String CUSTOMER_KEY = "bukae_c_customer";
    private static final TossPaymentsProperties TOSS_PROPERTIES = new TossPaymentsProperties(
            "test-client-key",
            "test-secret-key",
            URI.create("https://api.tosspayments.com"),
            URI.create("https://sandbox.bukae.app/billing/toss"),
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            1);

    private BillingCheckoutSessionRepository repository;
    private AccountLifecycleFence lifecycleFence;
    private BillingCustomerKeyFactory customerKeyFactory;
    private TopUpEligibilityService topUpEligibilityService;
    private TopUpPurchaseApplicationService topUpPurchaseApplicationService;
    private BillingCheckoutService service;

    @BeforeEach
    void setUp() {
        repository = mock(BillingCheckoutSessionRepository.class);
        lifecycleFence = mock(AccountLifecycleFence.class);
        customerKeyFactory = mock(BillingCustomerKeyFactory.class);
        topUpEligibilityService = mock(TopUpEligibilityService.class);
        topUpPurchaseApplicationService = mock(TopUpPurchaseApplicationService.class);
        given(customerKeyFactory.forUser(USER_ID)).willReturn(CUSTOMER_KEY);
        given(repository.save(any(BillingCheckoutSession.class)))
                .willAnswer(invocation -> invocation.getArgument(0));
        service = new BillingCheckoutService(
                new BillingProperties(true, "toss"),
                TOSS_PROPERTIES,
                new CreditPolicyCatalogV1(),
                repository,
                lifecycleFence,
                customerKeyFactory,
                topUpEligibilityService,
                topUpPurchaseApplicationService,
                Clock.fixed(NOW, ApplicationClockConfig.SEOUL_ZONE));
    }

    @Test
    void createsMonthlyCheckoutSessionFromServerCatalogAndConfig() {
        given(repository.findByUserIdAndIdempotencyKeyForUpdate(USER_ID, IDEMPOTENCY_KEY))
                .willReturn(Optional.empty());

        BillingCheckoutSessionResponse response = service.createSession(
                USER_ID, BillingProductCode.PRO_MONTHLY, IDEMPOTENCY_KEY);

        assertThat(response.provider()).isEqualTo("TOSS");
        assertThat(response.flow()).isEqualTo(BillingFlow.BILLING_AUTH);
        assertThat(response.clientKey()).isEqualTo("test-client-key");
        assertThat(response.customerKey()).isEqualTo(CUSTOMER_KEY);
        assertThat(response.orderName()).isEqualTo("Bukae Pro 월간");
        assertThat(response.amount()).isEqualTo(15_900L);
        assertThat(response.currency()).isEqualTo("KRW");
        assertThat(response.successUrl()).isEqualTo("https://sandbox.bukae.app/billing/toss/success?checkoutSessionId=" + response.checkoutSessionId());
        assertThat(response.failUrl()).isEqualTo("https://sandbox.bukae.app/billing/toss/fail?checkoutSessionId=" + response.checkoutSessionId());
        assertThat(response.expiresAt()).isEqualTo(NOW.plusSeconds(30 * 60L));
        assertThat(response.orderId()).matches("[A-Za-z0-9_-]{6,64}");

        ArgumentCaptor<BillingCheckoutSession> captor = ArgumentCaptor.forClass(BillingCheckoutSession.class);
        verify(repository).save(captor.capture());
        BillingCheckoutSession saved = captor.getValue();
        assertThat(saved.getProductCode()).isEqualTo(BillingProductCode.PRO_MONTHLY);
        assertThat(saved.getStatus()).isEqualTo(BillingCheckoutStatus.CREATED);
        assertThat(saved.getProvider()).isEqualTo("TOSS");
        assertThat(saved.getProviderOrderId()).isEqualTo(response.orderId());
        assertThat(saved.getExpiresAt()).isEqualTo(
                LocalDateTime.ofInstant(response.expiresAt(), ApplicationClockConfig.SEOUL_ZONE));
    }

    @Test
    void createsSixMonthCheckoutSessionWithCatalogPrice() {
        given(repository.findByUserIdAndIdempotencyKeyForUpdate(USER_ID, IDEMPOTENCY_KEY))
                .willReturn(Optional.empty());

        BillingCheckoutSessionResponse response = service.createSession(
                USER_ID, BillingProductCode.PRO_SIX_MONTH, IDEMPOTENCY_KEY);

        assertThat(response.amount()).isEqualTo(59_400L);
        assertThat(response.orderName()).isEqualTo("Bukae Pro 6개월");
    }

    @Test
    void sameUserAndIdempotencyKeyReturnsSameSessionWithoutSaving() {
        BillingCheckoutSession existing = session(BillingProductCode.PRO_MONTHLY, USER_ID, IDEMPOTENCY_KEY);
        given(repository.findByUserIdAndIdempotencyKeyForUpdate(USER_ID, IDEMPOTENCY_KEY))
                .willReturn(Optional.of(existing));

        BillingCheckoutSessionResponse response = service.createSession(
                USER_ID, BillingProductCode.PRO_MONTHLY, IDEMPOTENCY_KEY);

        assertThat(response.checkoutSessionId()).isEqualTo(existing.getCheckoutSessionId());
        assertThat(response.orderId()).isEqualTo(existing.getProviderOrderId());
        verify(repository, never()).save(any(BillingCheckoutSession.class));
    }

    @Test
    void sameIdempotencyKeyWithDifferentProductIsConflict() {
        BillingCheckoutSession existing = session(BillingProductCode.PRO_MONTHLY, USER_ID, IDEMPOTENCY_KEY);
        given(repository.findByUserIdAndIdempotencyKeyForUpdate(USER_ID, IDEMPOTENCY_KEY))
                .willReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.createSession(
                USER_ID, BillingProductCode.PRO_SIX_MONTH, IDEMPOTENCY_KEY))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.PAYMENT_STATE_CONFLICT);
    }

    @Test
    void createsTopUpCheckoutOnlyForEligibleProUser() {
        Subscription subscription = mock(Subscription.class);
        UUID subscriptionId = UUID.randomUUID();
        given(subscription.getSubscriptionId()).willReturn(subscriptionId);
        given(topUpEligibilityService.requireEligibleForUpdate(eq(USER_ID), any())).willReturn(subscription);

        BillingCheckoutSessionResponse response = service.createSession(
                USER_ID, BillingProductCode.TOP_UP_7000, IDEMPOTENCY_KEY);

        assertThat(response.flow()).isEqualTo(BillingFlow.ONE_TIME_PAYMENT);
        assertThat(response.amount()).isEqualTo(9_900L);
        assertThat(response.orderName()).isEqualTo("Bukae Pro 크레딧 7,000 충전");
        assertThat(response.successUrl()).contains("checkoutSessionId=" + response.checkoutSessionId());
        verify(topUpPurchaseApplicationService).createForBillingCheckout(
                eq(USER_ID), eq(BillingProductCode.TOP_UP_7000), eq(subscriptionId), eq(response.checkoutSessionId()),
                eq(response.orderId()), any());
    }

    @Test
    void createsServicePassCheckoutThroughTheTopUpPathWithDistinctOrderName() {
        BillingCheckoutSessionResponse response = service.createSession(
                USER_ID, BillingProductCode.SERVICE_PASS_7000, "service-pass-key");

        assertThat(response.flow()).isEqualTo(BillingFlow.ONE_TIME_PAYMENT);
        assertThat(response.amount()).isEqualTo(9_900L);
        assertThat(response.orderName()).isEqualTo("Bukae 서비스 이용권 23회");
        verify(topUpPurchaseApplicationService).createForBillingCheckout(
                eq(USER_ID), eq(BillingProductCode.SERVICE_PASS_7000), isNull(), eq(response.checkoutSessionId()),
                eq(response.orderId()), any());
        verifyNoInteractions(topUpEligibilityService);
    }

    @Test
    void topUpOrderNameIsStableForCreateAndStatus() {
        Subscription subscription = mock(Subscription.class);
        given(subscription.getSubscriptionId()).willReturn(UUID.randomUUID());
        given(topUpEligibilityService.requireEligibleForUpdate(eq(USER_ID), any())).willReturn(subscription);
        BillingCheckoutSessionResponse response = service.createSession(USER_ID, BillingProductCode.TOP_UP_7000, IDEMPOTENCY_KEY);
        assertThat(response.orderName()).isEqualTo("Bukae Pro 크레딧 7,000 충전");
        BillingCheckoutSession existing = session(BillingProductCode.TOP_UP_7000, USER_ID, IDEMPOTENCY_KEY);
        given(repository.findById(existing.getCheckoutSessionId())).willReturn(Optional.of(existing));
        assertThat(service.getSession(USER_ID, existing.getCheckoutSessionId()).orderName()).isEqualTo(response.orderName());
    }

    @Test
    void disabledPurchaseOrNonTossAdapterFailsClosed() {
        BillingCheckoutService disabled = new BillingCheckoutService(
                new BillingProperties(false, "toss"),
                TOSS_PROPERTIES,
                new CreditPolicyCatalogV1(),
                repository,
                lifecycleFence,
                customerKeyFactory,
                topUpEligibilityService,
                topUpPurchaseApplicationService,
                Clock.fixed(NOW, ApplicationClockConfig.SEOUL_ZONE));

        assertThatThrownBy(() -> disabled.createSession(USER_ID, BillingProductCode.PRO_MONTHLY, IDEMPOTENCY_KEY))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.PAYMENT_PURCHASE_DISABLED);
        verifyNoFenceOrRepositoryCalls();
    }

    @Test
    void getSessionIsOwnerScopedAndReturnsCurrentStatus() {
        BillingCheckoutSession existing = session(BillingProductCode.PRO_MONTHLY, USER_ID, IDEMPOTENCY_KEY);
        given(repository.findById(existing.getCheckoutSessionId())).willReturn(Optional.of(existing));

        BillingCheckoutStatusResponse response = service.getSession(USER_ID, existing.getCheckoutSessionId());

        assertThat(response.checkoutSessionId()).isEqualTo(existing.getCheckoutSessionId());
        assertThat(response.status()).isEqualTo(BillingCheckoutStatus.CREATED);
        assertThat(response.orderId()).isEqualTo(existing.getProviderOrderId());
    }

    @Test
    void getForeignSessionIsHiddenAsNotFound() {
        BillingCheckoutSession existing = session(BillingProductCode.PRO_MONTHLY, USER_ID, IDEMPOTENCY_KEY);
        given(repository.findById(existing.getCheckoutSessionId())).willReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.getSession(
                UUID.fromString("7f7f8ec4-bb5e-4ae9-9865-d48d9c7dbbdd"), existing.getCheckoutSessionId()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void fencesBeforeAdvisoryAndRowLock() {
        given(repository.findByUserIdAndIdempotencyKeyForUpdate(USER_ID, IDEMPOTENCY_KEY))
                .willReturn(Optional.empty());

        service.createSession(USER_ID, BillingProductCode.PRO_MONTHLY, IDEMPOTENCY_KEY);

        var order = inOrder(lifecycleFence, repository);
        order.verify(lifecycleFence).lockActive(USER_ID);
        order.verify(repository).lockIdempotencyKey(USER_ID + ":" + IDEMPOTENCY_KEY);
        order.verify(repository).findByUserIdAndIdempotencyKeyForUpdate(USER_ID, IDEMPOTENCY_KEY);
    }

    private BillingCheckoutSession session(
            BillingProductCode productCode, UUID userId, String idempotencyKey) {
        return BillingCheckoutSession.builder()
                .checkoutSessionId(UUID.fromString("8f2a1fc6-6db0-45fd-82b5-688478d01a48"))
                .userId(userId)
                .productCode(productCode)
                .flow(BillingFlow.BILLING_AUTH)
                .provider("TOSS")
                .customerKey(CUSTOMER_KEY)
                .providerOrderId("bukae_existing_order_1")
                .amountKrw(productCode == BillingProductCode.PRO_MONTHLY ? 15_900L
                        : productCode.isTopUpProduct() ? 9_900L : 59_400L)
                .currency("KRW")
                .idempotencyKey(idempotencyKey)
                .status(BillingCheckoutStatus.CREATED)
                .expiresAt(LocalDateTime.ofInstant(NOW.plusSeconds(30 * 60L), ApplicationClockConfig.SEOUL_ZONE))
                .build();
    }

    private void verifyNoFenceOrRepositoryCalls() {
        verifyNoInteractions(lifecycleFence, repository);
    }
}
