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
    private final ConcurrentMap<String, RefundOutcome> refundOutcomes = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, UUID> refundAttempts = new ConcurrentHashMap<>();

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

    @Override
    public RefundOutcome refund(String paymentReference, long amount, UUID attemptId) {
        PaymentSnapshot current = status(paymentReference);
        if (attemptId == null || current.amount() != amount) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        UUID existingAttempt = refundAttempts.putIfAbsent(paymentReference, attemptId);
        if (existingAttempt != null && !existingAttempt.equals(attemptId)) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        if (current.status() == PaymentStatus.REFUNDED) return RefundOutcome.SUCCEEDED;
        if (current.status() != PaymentStatus.PAID) throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        RefundOutcome outcome = refundOutcomes.getOrDefault(paymentReference, RefundOutcome.UNKNOWN);
        if (outcome == RefundOutcome.SUCCEEDED) {
            payments.put(paymentReference, new PaymentSnapshot(PaymentStatus.REFUNDED, current.amount(), current.currency()));
        } else if (outcome == RefundOutcome.FAILED) {
            refundAttempts.remove(paymentReference, attemptId);
        }
        return outcome;
    }

    public void setRefundOutcome(String paymentReference, RefundOutcome outcome) {
        if (!payments.containsKey(paymentReference) || outcome == null) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        refundOutcomes.put(paymentReference, outcome);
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
