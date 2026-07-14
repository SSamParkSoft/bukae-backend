package com.java.bukae.user.service.payment;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
@Profile({"local", "test"})
public class ManualPaymentAdapter implements PaymentPort {
    private final ConcurrentMap<String, PaymentSnapshot> payments = new ConcurrentHashMap<>();

    @Override
    public String initialize(UUID purchaseId, long priceKrw) {
        if (purchaseId == null || priceKrw <= 0) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        String reference = "manual:" + purchaseId;
        payments.putIfAbsent(reference, new PaymentSnapshot(PaymentStatus.CREATED, priceKrw, "KRW"));
        return reference;
    }

    @Override
    public PaymentSnapshot status(String paymentReference) {
        PaymentSnapshot snapshot = payments.get(paymentReference);
        if (snapshot == null) throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        return snapshot;
    }

    public void markPaid(String paymentReference) {
        transition(paymentReference, PaymentStatus.CREATED, PaymentStatus.PAID);
    }

    public void markRefunded(String paymentReference) {
        transition(paymentReference, PaymentStatus.PAID, PaymentStatus.REFUNDED);
    }

    public void markFailed(String paymentReference) {
        transition(paymentReference, PaymentStatus.CREATED, PaymentStatus.FAILED);
    }

    private void transition(String reference, PaymentStatus expected, PaymentStatus next) {
        payments.compute(reference, (key, current) -> {
            if (current == null || (current.status() != expected && current.status() != next)) {
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
            }
            return new PaymentSnapshot(next, current.amount(), current.currency());
        });
    }
}
