package com.java.bukae.user.service.payment;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@Profile("!local & !test")
@ConditionalOnExpression("'${app.billing.payment-adapter:disabled}' != 'toss'")
public class DisabledSubscriptionRefundAdapter implements SubscriptionRefundPort {
    @Override
    public boolean enabled() {
        return false;
    }

    @Override
    public RefundOutcome refund(UUID subscriptionId, long amountKrw, UUID attemptId) {
        throw new BusinessException(ErrorCode.SUBSCRIPTION_REFUND_DISABLED);
    }

    @Override
    public RefundOutcome status(UUID subscriptionId, long amountKrw, UUID attemptId) {
        throw new BusinessException(ErrorCode.SUBSCRIPTION_REFUND_DISABLED);
    }
}
