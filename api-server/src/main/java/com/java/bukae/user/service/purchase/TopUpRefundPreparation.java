package com.java.bukae.user.service.purchase;

import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.purchase.TopUpRefundProviderStatus;

import java.util.UUID;

public record TopUpRefundPreparation(CreditEvent event, UUID attemptId, long priceKrw,
                                     TopUpRefundProviderStatus providerStatus,
                                     boolean providerCallClaimed) {
    public TopUpRefundPreparation(CreditEvent event, UUID attemptId, long priceKrw) {
        this(event, attemptId, priceKrw, TopUpRefundProviderStatus.PREPARED, true);
    }

    public TopUpRefundPreparation(CreditEvent event, UUID attemptId, long priceKrw,
                                  TopUpRefundProviderStatus providerStatus) {
        this(event, attemptId, priceKrw, providerStatus, false);
    }
}
