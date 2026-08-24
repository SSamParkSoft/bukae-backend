package com.java.bukae.user.scheduler;

import com.java.bukae.user.service.subscription.SubscriptionRenewalReconciliationService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component @RequiredArgsConstructor
public class SubscriptionRenewalReconciliationScheduler {
    private final SubscriptionRenewalReconciliationService reconciliationService;
    @Scheduled(fixedDelayString = "${app.billing.renewal-reconciliation-interval-ms:30000}")
    public void run() { reconciliationService.reconcileConfiguredTarget(); }
}
