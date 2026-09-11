package com.java.bukae.user.service.payment;

import org.springframework.context.annotation.Profile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@Profile("!local & !test")
@ConditionalOnExpression("'${app.billing.payment-adapter:disabled}' != 'toss'")
public class DisabledTopUpRefundAdapter implements TopUpRefundPort {
    @Override public boolean enabled() { return false; }
    @Override public RefundOutcome refund(String paymentReference, long amountKrw, UUID attemptId) { return RefundOutcome.UNKNOWN; }
    @Override public RefundOutcome status(String paymentReference, long amountKrw, UUID attemptId) { return RefundOutcome.UNKNOWN; }
}
