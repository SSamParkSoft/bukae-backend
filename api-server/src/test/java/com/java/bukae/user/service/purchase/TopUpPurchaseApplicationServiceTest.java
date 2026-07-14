package com.java.bukae.user.service.purchase;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.payment.PaymentPort;
import org.junit.jupiter.api.Test;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
                repository, paymentPort, transactionService, Clock.systemUTC());

        assertThatThrownBy(() -> service.request(null, null))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PAYMENT_PURCHASE_DISABLED);
        verifyNoInteractions(eligibility, repository, paymentPort, transactionService);
    }
}
