package com.java.bukae.user.service.subscription;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionRefundReconciliationItemService {
    private final SubscriptionRefundApplicationService applicationService;

    public boolean reconcile(UUID subscriptionId) {
        if (!applicationService.isEnabled()) return false;
        applicationService.reconcileRefund(subscriptionId);
        return true;
    }
}
