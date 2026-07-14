package com.java.bukae.user.scheduler;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.service.credit.CreditExpiryService;
import com.java.bukae.user.service.subscription.SubscriptionPeriodGrantService;
import com.java.bukae.user.service.subscription.SubscriptionEndingService;
import com.java.bukae.user.service.subscription.SubscriptionRefundReconciliationService;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

class SubscriptionCreditSchedulerTest {
    @Test
    void expiryDispatcher_shouldCatchFailuresAndPagePastOneHundredPoisonBuckets() {
        SubscriptionPeriodGrantService grants = mock(SubscriptionPeriodGrantService.class);
        CreditBucketRepository buckets = mock(CreditBucketRepository.class);
        CreditExpiryService expiry = mock(CreditExpiryService.class);
        LocalDateTime now = LocalDateTime.of(2026, 7, 14, 10, 0);
        Clock clock = Clock.fixed(now.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(), ApplicationClockConfig.SEOUL_ZONE);
        List<CreditBucketRepository.ExpiredBucketCandidate> poison = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            poison.add(candidate(now.minusDays(2).plusSeconds(index), UUID.randomUUID()));
        }
        CreditBucketRepository.ExpiredBucketCandidate last = poison.getLast();
        CreditBucketRepository.ExpiredBucketCandidate healthy = candidate(now.minusDays(1), UUID.randomUUID());
        given(buckets.findExpiredPlanBucketCandidatesAfter(
                now, LocalDateTime.of(1970, 1, 1, 0, 0), new UUID(0L, 0L), 100)).willReturn(poison);
        given(buckets.findExpiredPlanBucketCandidatesAfter(
                now, last.getExpiresAt(), last.getBucketId(), 100)).willReturn(List.of(healthy));
        for (CreditBucketRepository.ExpiredBucketCandidate candidate : poison) {
            given(expiry.expireAvailable(candidate.getBucketId(), now)).willThrow(new IllegalStateException("poison"));
        }

        new SubscriptionCreditScheduler(grants, buckets, expiry, clock,
                mock(SubscriptionEndingService.class),
                mock(SubscriptionRefundReconciliationService.class)).expirePlanCredits();

        verify(expiry).expireAvailable(healthy.getBucketId(), now);
    }

    private CreditBucketRepository.ExpiredBucketCandidate candidate(LocalDateTime expiresAt, UUID bucketId) {
        CreditBucketRepository.ExpiredBucketCandidate candidate = mock(CreditBucketRepository.ExpiredBucketCandidate.class);
        given(candidate.getExpiresAt()).willReturn(expiresAt);
        given(candidate.getBucketId()).willReturn(bucketId);
        return candidate;
    }
}
