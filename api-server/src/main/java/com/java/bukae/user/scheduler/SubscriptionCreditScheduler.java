package com.java.bukae.user.scheduler;

import com.java.bukae.user.service.credit.CreditExpiryService;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.service.subscription.SubscriptionPeriodGrantService;
import com.java.bukae.config.ApplicationClockConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class SubscriptionCreditScheduler {
    private static final int EXPIRY_BATCH_SIZE = 100;

    private final SubscriptionPeriodGrantService periodGrantService;
    private final CreditBucketRepository bucketRepository;
    private final CreditExpiryService expiryService;
    private final Clock applicationClock;

    @Scheduled(fixedDelay = 60_000L, initialDelay = 15_000L)
    public void grantDuePeriods() {
        periodGrantService.grantDuePeriods();
    }

    @Scheduled(fixedDelay = 60_000L, initialDelay = 30_000L)
    public void expirePlanCredits() {
        LocalDateTime now = LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
        for (UUID bucketId : bucketRepository.findExpiredPlanBucketIds(now, EXPIRY_BATCH_SIZE)) {
            expiryService.expireAvailable(bucketId, now);
        }
    }
}
