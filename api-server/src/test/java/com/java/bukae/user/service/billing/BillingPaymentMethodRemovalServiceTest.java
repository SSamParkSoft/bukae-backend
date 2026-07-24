package com.java.bukae.user.service.billing;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.BillingKeyCipher;
import com.java.bukae.user.service.payment.TossPaymentFailure;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BillingPaymentMethodRemovalServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID METHOD_ID = UUID.randomUUID();

    @Test
    void successfulDeleteDisablesBeforeProviderAndThenMarksDeleted() {
        BillingPaymentMethod method = method();
        Fixture fixture = fixture(method);
        doAnswer(invocation -> {
            assertThat(method.getStatus()).isEqualTo("DISABLED");
            assertThat(method.isActive()).isFalse();
            return null;
        }).when(fixture.client).deleteBillingKey("billing-key");

        BillingPaymentMethodRemovalService.RemovalResult result = fixture.service.remove(USER_ID, METHOD_ID);

        assertThat(result.status()).isEqualTo("DELETED");
        assertThat(result.reRegistrationRequired()).isTrue();
        assertThat(method.getStatus()).isEqualTo("DELETED");
        verify(fixture.client).deleteBillingKey("billing-key");
    }

    @Test
    void permanentProviderRejectionKeepsLocallyDisabledAndRequiresReview() {
        BillingPaymentMethod method = method();
        Fixture fixture = fixture(method);
        doThrow(new TossPaymentFailure(TossPaymentFailure.Category.PERMANENT, "INVALID_BILLING_KEY", 400))
                .when(fixture.client).deleteBillingKey("billing-key");

        BillingPaymentMethodRemovalService.RemovalResult result = fixture.service.remove(USER_ID, METHOD_ID);

        assertThat(result.status()).isEqualTo("REVIEW_REQUIRED");
        assertThat(result.reRegistrationRequired()).isTrue();
        assertThat(method.getStatus()).isEqualTo("DISABLED");
        assertThat(method.isActive()).isFalse();
    }

    @Test
    void activeSubscriptionBlocksBeforeProviderCall() {
        BillingPaymentMethod method = method();
        Fixture fixture = fixture(method);
        when(fixture.subscriptionRepository.existsByUserIdAndStatusIn(eq(USER_ID), any())).thenReturn(true);

        assertThatThrownBy(() -> fixture.service.remove(USER_ID, METHOD_ID))
                .isInstanceOf(BusinessException.class);
        assertThat(method.getStatus()).isEqualTo("ACTIVE");
        verifyNoInteractions(fixture.client);
    }

    @Test
    void createdCheckoutDoesNotBlockAndRetainedCheckoutStatesStillBlock() {
        BillingPaymentMethod method = method();
        Fixture fixture = fixture(method);
        when(fixture.checkoutSessionRepository.existsByUserIdAndStatusIn(eq(USER_ID), any()))
                .thenAnswer(invocation -> {
                    Collection<BillingCheckoutStatus> statuses = invocation.getArgument(1);
                    assertThat(statuses).containsExactlyInAnyOrder(
                            BillingCheckoutStatus.AUTHENTICATED,
                            BillingCheckoutStatus.CONFIRMING,
                            BillingCheckoutStatus.REVIEW_REQUIRED);
                    return false;
                });

        BillingPaymentMethodRemovalService.RemovalResult result = fixture.service.remove(USER_ID, METHOD_ID);

        assertThat(result.status()).isEqualTo("DELETED");
        verify(fixture.client).deleteBillingKey("billing-key");

        BillingPaymentMethod blockedMethod = method();
        Fixture blockedFixture = fixture(blockedMethod);
        when(blockedFixture.checkoutSessionRepository.existsByUserIdAndStatusIn(eq(USER_ID), any()))
                .thenReturn(true);

        assertThatThrownBy(() -> blockedFixture.service.remove(USER_ID, METHOD_ID))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(blockedFixture.client);
    }

    private Fixture fixture(BillingPaymentMethod method) {
        BillingPaymentMethodRepository methods = mock(BillingPaymentMethodRepository.class);
        when(methods.findByIdForUpdate(METHOD_ID)).thenReturn(java.util.Optional.of(method));
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        BillingCheckoutSessionRepository sessions = mock(BillingCheckoutSessionRepository.class);
        BillingRenewalAttemptRepository renewals = mock(BillingRenewalAttemptRepository.class);
        PaymentTransactionRepository transactions = mock(PaymentTransactionRepository.class);
        BillingKeyCipher cipher = mock(BillingKeyCipher.class);
        when(cipher.decrypt("ciphertext")).thenReturn("billing-key");
        TossPaymentsClient client = mock(TossPaymentsClient.class);
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        Clock clock = Clock.fixed(Instant.parse("2026-07-23T00:00:00Z"), ZoneOffset.UTC);
        return new Fixture(new BillingPaymentMethodRemovalService(methods, subscriptions, sessions, renewals,
                transactions, cipher, client, fence, clock, new ImmediateTransactionManager()),
                client, subscriptions, sessions);
    }

    private BillingPaymentMethod method() {
        return BillingPaymentMethod.builder()
                .paymentMethodId(METHOD_ID).userId(USER_ID).provider("TOSS")
                .customerKey("customer-key").billingKeyCiphertext("ciphertext")
                .encryptionKeyVersion(1).status("ACTIVE").active(true)
                .registeredAt(java.time.LocalDateTime.of(2026, 7, 22, 0, 0)).version(0L).build();
    }

    private record Fixture(BillingPaymentMethodRemovalService service,
                           TossPaymentsClient client,
                           SubscriptionRepository subscriptionRepository,
                           BillingCheckoutSessionRepository checkoutSessionRepository) { }

    private static final class ImmediateTransactionManager extends AbstractPlatformTransactionManager {
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object transaction, org.springframework.transaction.TransactionDefinition definition) { }
        @Override protected void doCommit(DefaultTransactionStatus status) { }
        @Override protected void doRollback(DefaultTransactionStatus status) { }
    }
}
