package com.java.bukae.user.scheduler;

import com.java.bukae.user.service.credit.CreditExpiryService;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.service.subscription.SubscriptionPeriodGrantService;
import com.java.bukae.user.service.subscription.SubscriptionEndingService;
import com.java.bukae.user.service.subscription.SubscriptionRefundReconciliationService;
import com.java.bukae.config.ApplicationClockConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class SubscriptionCreditScheduler {
    private static final int EXPIRY_BATCH_SIZE = 100;

    private final SubscriptionPeriodGrantService periodGrantService;
    private final CreditBucketRepository bucketRepository;
    private final CreditExpiryService expiryService;
    private final Clock applicationClock;
    private final SubscriptionEndingService endingService;
    private final SubscriptionRefundReconciliationService refundReconciliationService;

    @Scheduled(fixedDelay = 60_000L, initialDelay = 15_000L)
    public void grantDuePeriods() {
        periodGrantService.grantDuePeriods();
    }

    @Scheduled(fixedDelay = 60_000L, initialDelay = 45_000L)
    public void endDueSubscriptions() {
        endingService.endDueSubscriptions();
    }

    @Scheduled(fixedDelay = 60_000L, initialDelay = 50_000L)
    public void reconcileSubscriptionRefunds() {
        refundReconciliationService.reconcileReviews();
    }

    @Scheduled(fixedDelay = 60_000L, initialDelay = 30_000L)
    public void expirePlanCredits() {
        LocalDateTime now = LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
        LocalDateTime afterExpiresAt = LocalDateTime.of(1970, 1, 1, 0, 0);
        UUID afterBucketId = new UUID(0L, 0L);
        while (true) {
            List<CreditBucketRepository.ExpiredBucketCandidate> candidates =
                    bucketRepository.findExpiredPlanBucketCandidatesAfter(
                            now, afterExpiresAt, afterBucketId, EXPIRY_BATCH_SIZE);
            if (candidates.isEmpty()) break;
            for (CreditBucketRepository.ExpiredBucketCandidate candidate : candidates) {
                try {
                    expiryService.expireAvailable(candidate.getBucketId(), now);
                } catch (RuntimeException exception) {
                    log.error("PLAN 크레딧 만료 실패; 다음 버킷을 계속 처리합니다: bucket_id={}",
                            candidate.getBucketId(), exception);
                }
            }
            CreditBucketRepository.ExpiredBucketCandidate last = candidates.getLast();
            afterExpiresAt = last.getExpiresAt();
            afterBucketId = last.getBucketId();
            if (candidates.size() < EXPIRY_BATCH_SIZE) break;
        }
    }
}
