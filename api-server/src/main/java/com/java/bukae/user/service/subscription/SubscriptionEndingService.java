package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class SubscriptionEndingService {
    private static final int BATCH_SIZE = 100;
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionEndingItemService itemService;
    private final Clock applicationClock;

    /** Closes subscriptions whose scheduled cancellation was deferred by a gift. */
    public int endDueGiftDeferredSubscriptions() {
        LocalDateTime now = LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
        LocalDateTime afterEndAt = LocalDateTime.of(1970, 1, 1, 0, 0);
        UUID afterId = new UUID(0L, 0L);
        int ended = 0;
        while (true) {
            List<SubscriptionRepository.EndingCandidate> candidates =
                    subscriptionRepository.findGiftEndingCandidatesAfter(now, afterEndAt, afterId, BATCH_SIZE);
            if (candidates.isEmpty()) break;
            for (SubscriptionRepository.EndingCandidate candidate : candidates) {
                try {
                    if (itemService.endGiftIfDue(candidate.getSubscriptionId(), now)) ended++;
                } catch (RuntimeException exception) {
                    log.error("구독 종료 실패; 다음 구독을 계속 처리합니다: subscription_id={}",
                            candidate.getSubscriptionId(), exception);
                }
            }
            SubscriptionRepository.EndingCandidate last = candidates.getLast();
            afterEndAt = last.getEffectiveServiceEndAt();
            afterId = last.getSubscriptionId();
            if (candidates.size() < BATCH_SIZE) break;
        }
        return ended;
    }
}
