package com.java.bukae.user.service.payment;

import java.util.UUID;

public interface PaymentPort {
    String initialize(UUID purchaseId, long priceKrw);
    PaymentSnapshot status(String paymentReference);
    RefundOutcome refund(String paymentReference, long amount, UUID attemptId);
}
