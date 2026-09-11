package com.java.bukae.user.service.payment;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@Profile({"local", "test"})
public class ManualTopUpRefundAdapter implements TopUpRefundPort {
    private final PaymentPort paymentPort;

    public ManualTopUpRefundAdapter(PaymentPort paymentPort) {
        this.paymentPort = paymentPort;
    }

    @Override public boolean enabled() { return true; }

    @Override
    public RefundOutcome refund(String paymentReference, long amountKrw, UUID attemptId) {
        return paymentPort.refund(paymentReference, amountKrw, attemptId);
    }

    @Override
    public RefundOutcome status(String paymentReference, long amountKrw, UUID attemptId) {
        PaymentSnapshot snapshot = paymentPort.status(paymentReference);
        if (snapshot.amount() != amountKrw || !"KRW".equals(snapshot.currency())) return RefundOutcome.UNKNOWN;
        return snapshot.status() == PaymentStatus.REFUNDED ? RefundOutcome.SUCCEEDED : RefundOutcome.UNKNOWN;
    }
}
