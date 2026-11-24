package com.java.bukae.user.scheduler;

import com.java.bukae.user.service.subscription.SubscriptionEndingService;
import com.java.bukae.user.service.subscription.SubscriptionRenewalService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class SubscriptionRenewalScheduler {
    private final SubscriptionRenewalService renewalService;
    private final SubscriptionEndingService endingService;

    @Scheduled(fixedDelayString = "${app.billing.renewal-interval-ms:30000}")
    public void run() {
        try {
            // Gift expiry does not depend on the payment adapter being enabled.
            endingService.endDueGiftDeferredSubscriptions();
        } catch (RuntimeException exception) {
            log.warn("gift-deferred subscription ending batch failed; type={}", exception.getClass().getSimpleName());
        }
        try {
            renewalService.runOnce();
        } catch (RuntimeException exception) {
            log.warn("subscription renewal batch failed; type={}", exception.getClass().getSimpleName());
        }
    }
}
