package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.user.config.TossPaymentsProperties;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.BillingKeyCipher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class BillingAuthorizationTransactionServiceTest {
    private static final UUID USER_ID = UUID.fromString("6e9d7e31-4fd0-4d77-bf20-9f22d11fd9e7");
    private static final UUID SESSION_ID = UUID.fromString("8f2a1fc6-6db0-45fd-82b5-688478d01a48");
    private static final String CUSTOMER_KEY = "bukae_c_customer";
    private static final Instant NOW = Instant.parse("2026-07-22T00:00:00Z");

    private BillingCheckoutSessionRepository sessionRepository;
    private BillingPaymentMethodRepository paymentMethodRepository;
    private AccountLifecycleFence lifecycleFence;
    private BillingKeyCipher cipher;
    private BillingAuthorizationTransactionService service;

    @BeforeEach
    void setUp() {
        sessionRepository = mock(BillingCheckoutSessionRepository.class);
        paymentMethodRepository = mock(BillingPaymentMethodRepository.class);
        lifecycleFence = mock(AccountLifecycleFence.class);
        cipher = mock(BillingKeyCipher.class);
        service = new BillingAuthorizationTransactionService(
                sessionRepository, paymentMethodRepository, lifecycleFence, cipher,
                new TossPaymentsProperties("client", "secret", URI.create("https://api.toss.test"),
                        URI.create("https://bukae.test/billing"), "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", 1),
                Clock.fixed(NOW, ApplicationClockConfig.SEOUL_ZONE));
    }

    @Test
    void claimLocksOwnerAndMovesCreatedToConfirming() {
        BillingCheckoutSession session = session(BillingCheckoutStatus.CREATED);
        given(sessionRepository.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));

        BillingAuthorizationTransactionService.Claim claim = service.claim(USER_ID, SESSION_ID, CUSTOMER_KEY);

        assertThat(claim.outcome()).isEqualTo(BillingAuthorizationTransactionService.ClaimOutcome.CLAIMED);
        assertThat(session.getStatus()).isEqualTo(BillingCheckoutStatus.CONFIRMING);
        var order = inOrder(lifecycleFence, sessionRepository);
        order.verify(lifecycleFence).lockActive(USER_ID);
        order.verify(sessionRepository).findByIdForUpdate(SESSION_ID);
    }

    @Test
    void claimRejectsWrongOwnerOrCustomerAndExpiredSession() {
        BillingCheckoutSession session = session(BillingCheckoutStatus.CREATED);
        given(sessionRepository.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));

        assertThatThrownBy(() -> service.claim(UUID.randomUUID(), SESSION_ID, CUSTOMER_KEY))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.claim(USER_ID, SESSION_ID, "other-customer"))
                .isInstanceOf(BusinessException.class);

        BillingCheckoutSession expired = session(BillingCheckoutStatus.CREATED);
        expired = BillingCheckoutSession.builder()
                .checkoutSessionId(SESSION_ID).userId(USER_ID).productCode(BillingProductCode.PRO_MONTHLY)
                .flow(BillingFlow.BILLING_AUTH).provider("TOSS").customerKey(CUSTOMER_KEY)
                .providerOrderId("bukae_order").amountKrw(13_800L).currency("KRW")
                .idempotencyKey("key").status(BillingCheckoutStatus.CREATED)
                .expiresAt(LocalDateTime.ofInstant(NOW.minusSeconds(1), ApplicationClockConfig.SEOUL_ZONE)).build();
        given(sessionRepository.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(expired));
        assertThatThrownBy(() -> service.claim(USER_ID, SESSION_ID, CUSTOMER_KEY))
                .isInstanceOf(BusinessException.class);
        assertThat(expired.getStatus()).isEqualTo(BillingCheckoutStatus.EXPIRED);
    }

    @Test
    void confirmingAndReviewRequiredClaimWithoutProviderAction() {
        given(sessionRepository.findByIdForUpdate(SESSION_ID))
                .willReturn(Optional.of(session(BillingCheckoutStatus.CONFIRMING)))
                .willReturn(Optional.of(session(BillingCheckoutStatus.REVIEW_REQUIRED)));

        assertThat(service.claim(USER_ID, SESSION_ID, CUSTOMER_KEY).outcome())
                .isEqualTo(BillingAuthorizationTransactionService.ClaimOutcome.CONFIRMING);
        assertThat(service.claim(USER_ID, SESSION_ID, CUSTOMER_KEY).outcome())
                .isEqualTo(BillingAuthorizationTransactionService.ClaimOutcome.REVIEW_REQUIRED);
    }

    @Test
    void paidSessionIsReusableForDuplicateConfirmationEvenAfterExpiry() {
        BillingCheckoutSession paid = BillingCheckoutSession.builder()
                .checkoutSessionId(SESSION_ID).userId(USER_ID).productCode(BillingProductCode.PRO_MONTHLY)
                .flow(BillingFlow.BILLING_AUTH).provider("TOSS").customerKey(CUSTOMER_KEY)
                .providerOrderId("bukae_order").amountKrw(13_800L).currency("KRW")
                .idempotencyKey("key").status(BillingCheckoutStatus.PAID)
                .expiresAt(LocalDateTime.ofInstant(NOW.minusSeconds(1), ApplicationClockConfig.SEOUL_ZONE)).build();
        given(sessionRepository.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(paid));

        assertThat(service.claim(USER_ID, SESSION_ID, CUSTOMER_KEY).outcome())
                .isEqualTo(BillingAuthorizationTransactionService.ClaimOutcome.AUTHENTICATED);
    }

    @Test
    void finalizeEncryptsLinksAndAuthenticatesWhileDisablingOldMethod() {
        BillingCheckoutSession session = session(BillingCheckoutStatus.CONFIRMING);
        BillingPaymentMethod old = paymentMethod(UUID.randomUUID());
        given(sessionRepository.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));
        given(paymentMethodRepository.findByCheckoutSessionIdForUpdate(SESSION_ID)).willReturn(Optional.empty());
        given(paymentMethodRepository.findActiveByUserIdAndProviderForUpdate(USER_ID, "TOSS"))
                .willReturn(Optional.of(old));
        given(cipher.encrypt("billing-secret")).willReturn("v1:ciphertext");
        given(paymentMethodRepository.save(any(BillingPaymentMethod.class)))
                .willAnswer(invocation -> invocation.getArgument(0));

        BillingAuthorizationTransactionService.Finalization result = service.finalizeSuccess(
                USER_ID, SESSION_ID, "billing-secret", CUSTOMER_KEY,
                "현대", "1234-****-****-5678");

        assertThat(result.status()).isEqualTo(BillingCheckoutStatus.AUTHENTICATED);
        assertThat(session.getStatus()).isEqualTo(BillingCheckoutStatus.AUTHENTICATED);
        assertThat(old.getStatus()).isEqualTo("DISABLED");
        verify(cipher).encrypt("billing-secret");
        verify(paymentMethodRepository).save(any(BillingPaymentMethod.class));
    }

    @Test
    void finalizeMasksUnmaskedCardNumberBeforePersistence() {
        BillingCheckoutSession session = session(BillingCheckoutStatus.CONFIRMING);
        given(sessionRepository.findByIdForUpdate(SESSION_ID)).willReturn(Optional.of(session));
        given(paymentMethodRepository.findByCheckoutSessionIdForUpdate(SESSION_ID)).willReturn(Optional.empty());
        given(paymentMethodRepository.findActiveByUserIdAndProviderForUpdate(USER_ID, "TOSS"))
                .willReturn(Optional.empty());
        given(cipher.encrypt("billing-secret")).willReturn("v1:ciphertext");
        given(paymentMethodRepository.save(any(BillingPaymentMethod.class)))
                .willAnswer(invocation -> invocation.getArgument(0));

        service.finalizeSuccess(USER_ID, SESSION_ID, "billing-secret", CUSTOMER_KEY, "현대", "1234567890123456");

        var captor = org.mockito.ArgumentCaptor.forClass(BillingPaymentMethod.class);
        verify(paymentMethodRepository).save(captor.capture());
        assertThat(captor.getValue().getCardNumberMasked()).isEqualTo("****3456");
    }

    private BillingCheckoutSession session(BillingCheckoutStatus status) {
        return BillingCheckoutSession.builder()
                .checkoutSessionId(SESSION_ID).userId(USER_ID).productCode(BillingProductCode.PRO_MONTHLY)
                .flow(BillingFlow.BILLING_AUTH).provider("TOSS").customerKey(CUSTOMER_KEY)
                .providerOrderId("bukae_order").amountKrw(13_800L).currency("KRW")
                .idempotencyKey("key").status(status)
                .expiresAt(LocalDateTime.ofInstant(NOW.plusSeconds(30 * 60L), ApplicationClockConfig.SEOUL_ZONE))
                .build();
    }

    private BillingPaymentMethod paymentMethod(UUID id) {
        return BillingPaymentMethod.builder()
                .paymentMethodId(id).userId(USER_ID).provider("TOSS").customerKey(CUSTOMER_KEY)
                .billingKeyCiphertext("v1:old").encryptionKeyVersion(1).status("ACTIVE")
                .active(true).registeredAt(LocalDateTime.ofInstant(NOW, ApplicationClockConfig.SEOUL_ZONE)).build();
    }
}
