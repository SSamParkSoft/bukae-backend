package com.java.bukae.user.service.payment;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@Profile("!local & !test")
public class DisabledPaymentAdapter implements PaymentPort {
    @Override
    public String initialize(UUID purchaseId, long priceKrw) {
        throw new BusinessException(ErrorCode.PAYMENT_PURCHASE_DISABLED);
    }

    @Override
    public PaymentSnapshot status(String paymentReference) {
        throw new BusinessException(ErrorCode.PAYMENT_PURCHASE_DISABLED);
    }

    @Override
    public RefundOutcome refund(String paymentReference, long amount, UUID attemptId) {
        throw new BusinessException(ErrorCode.PAYMENT_PURCHASE_DISABLED);
    }
}
