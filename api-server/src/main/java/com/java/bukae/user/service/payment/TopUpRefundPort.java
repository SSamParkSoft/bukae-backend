package com.java.bukae.user.service.payment;

import java.util.UUID;

public interface TopUpRefundPort {
    boolean enabled();
    RefundOutcome refund(String paymentReference, long amountKrw, UUID attemptId);
    RefundOutcome status(String paymentReference, long amountKrw, UUID attemptId);
}
