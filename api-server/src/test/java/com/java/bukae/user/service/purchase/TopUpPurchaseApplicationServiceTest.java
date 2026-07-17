package com.java.bukae.user.service.purchase;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.payment.PaymentPort;
import com.java.bukae.user.service.payment.RefundOutcome;
import com.java.bukae.user.entity.credit.CreditEvent;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class TopUpPurchaseApplicationServiceTest {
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
