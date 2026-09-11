package com.java.bukae.user.service.purchase;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.payment.PaymentPort;
import com.java.bukae.user.service.payment.RefundOutcome;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.mockito.InOrder;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class TopUpPurchaseApplicationServiceTest {
    @Test
    void billingCheckoutCreation_rejectsSubscriptionProducts() {
        TopUpPurchaseApplicationService service = new TopUpPurchaseApplicationService(
                new BillingProperties(true, "toss"), new CreditPolicyCatalogV1(),
                mock(TopUpEligibilityService.class), mock(TopUpPurchaseRepository.class),
                mock(PaymentPort.class), mock(TopUpPurchaseTransactionService.class), Clock.systemUTC(),
                mock(com.java.bukae.user.service.account.AccountLifecycleFence.class));

        assertThatThrownBy(() -> service.createForBillingCheckout(
                UUID.randomUUID(), BillingProductCode.PRO_MONTHLY, UUID.randomUUID(), UUID.randomUUID(),
                "order", java.time.LocalDateTime.now()))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    void request_locksAccountBeforeFirstPurchaseRepositoryMutation() {
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        TopUpEligibilityService eligibility = mock(TopUpEligibilityService.class);
        TopUpPurchaseRepository repository = mock(TopUpPurchaseRepository.class);
        PaymentPort paymentPort = mock(PaymentPort.class);
        TopUpPurchaseTransactionService transactionService = mock(TopUpPurchaseTransactionService.class);
        AccountLifecycleFence lifecycleFence = mock(AccountLifecycleFence.class);
        Subscription subscription = mock(Subscription.class);
        when(subscription.getSubscriptionId()).thenReturn(subscriptionId);
        when(eligibility.requireEligibleForUpdate(eq(userId), any())).thenReturn(subscription);
        when(repository.findByIdempotencyKey("topup-order")).thenReturn(java.util.Optional.empty());
        when(repository.save(any(TopUpPurchase.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentPort.initialize(any(UUID.class), anyLong())).thenReturn("manual:topup-order");

        TopUpPurchaseApplicationService service = new TopUpPurchaseApplicationService(
                new BillingProperties(true, "manual"), new CreditPolicyCatalogV1(), eligibility,
                repository, paymentPort, transactionService, Clock.systemUTC(), lifecycleFence);

        TopUpPurchase purchase = service.request(userId, "topup-order");

        assertThat(purchase.getStatus()).isEqualTo(TopUpPurchaseStatus.CREATED);
        InOrder lockOrder = inOrder(lifecycleFence, repository);
        lockOrder.verify(lifecycleFence).lockActive(userId);
        lockOrder.verify(repository).lockIdempotencyKey("topup-order");
    }

    @Test
    void disabledGuard_shouldRunBeforeInputEligibilityRepositoryAndPayment() {
        TopUpEligibilityService eligibility = mock(TopUpEligibilityService.class);
        TopUpPurchaseRepository repository = mock(TopUpPurchaseRepository.class);
        PaymentPort paymentPort = mock(PaymentPort.class);
        TopUpPurchaseTransactionService transactionService = mock(TopUpPurchaseTransactionService.class);
        TopUpPurchaseApplicationService service = new TopUpPurchaseApplicationService(
                new BillingProperties(false, "disabled"), new CreditPolicyCatalogV1(), eligibility,
                repository, paymentPort, transactionService, Clock.systemUTC(),
                mock(com.java.bukae.user.service.account.AccountLifecycleFence.class));

        assertThatThrownBy(() -> service.request(null, null))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PAYMENT_PURCHASE_DISABLED);
        verifyNoInteractions(eligibility, repository, paymentPort, transactionService);
    }

    @Test
    void refundCommand_shouldPrepareAndValidateCreditBeforeCallingProvider() {
        TopUpEligibilityService eligibility = mock(TopUpEligibilityService.class);
        TopUpPurchaseRepository repository = mock(TopUpPurchaseRepository.class);
        PaymentPort paymentPort = mock(PaymentPort.class);
        TopUpPurchaseTransactionService transactionService = mock(TopUpPurchaseTransactionService.class);
        TopUpPurchaseApplicationService service = new TopUpPurchaseApplicationService(
                new BillingProperties(true, "manual"), new CreditPolicyCatalogV1(), eligibility,
                repository, paymentPort, transactionService, Clock.systemUTC(),
                mock(com.java.bukae.user.service.account.AccountLifecycleFence.class));
        UUID purchaseId = UUID.randomUUID();
        when(transactionService.prepareRefund(eq(purchaseId), eq("payment"), any()))
                .thenThrow(new BusinessException(ErrorCode.TOP_UP_REFUND_NOT_ALLOWED));

        assertThatThrownBy(() -> service.requestRefund(purchaseId, "payment"))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.TOP_UP_REFUND_NOT_ALLOWED);
        verify(paymentPort, never()).refund(anyString(), anyLong(), any());
    }

    @Test
    void providerSuccessWithDbFinalizeFailure_shouldPersistReviewAttempt() {
        TopUpEligibilityService eligibility = mock(TopUpEligibilityService.class);
        TopUpPurchaseRepository repository = mock(TopUpPurchaseRepository.class);
        PaymentPort paymentPort = mock(PaymentPort.class);
        TopUpPurchaseTransactionService transactionService = mock(TopUpPurchaseTransactionService.class);
        TopUpPurchaseApplicationService service = new TopUpPurchaseApplicationService(
                new BillingProperties(true, "manual"), new CreditPolicyCatalogV1(), eligibility,
                repository, paymentPort, transactionService, Clock.systemUTC(),
                mock(com.java.bukae.user.service.account.AccountLifecycleFence.class));
        UUID purchaseId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        CreditEvent held = mock(CreditEvent.class);
        when(transactionService.prepareRefund(eq(purchaseId), eq("payment"), any()))
                .thenReturn(new TopUpRefundPreparation(held, attemptId, 10_000L));
        when(paymentPort.refund("payment", 10_000L, attemptId)).thenReturn(RefundOutcome.SUCCEEDED);
        when(transactionService.completeRefund(eq(purchaseId), eq("payment"), any()))
                .thenThrow(new IllegalStateException("database unavailable"));

        assertThat(service.requestRefund(purchaseId, "payment")).isSameAs(held);
        verify(transactionService).markRefundReviewRequired(
                purchaseId, "payment", "PROVIDER_REFUNDED_DB_FINALIZE_FAILED");
        verify(transactionService, never()).compensateRefund(any(), any(), any());
    }
}
