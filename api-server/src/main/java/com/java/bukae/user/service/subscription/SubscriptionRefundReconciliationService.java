package com.java.bukae.user.service.subscription;

import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class SubscriptionRefundReconciliationService {
    private static final int BATCH_SIZE = 100;
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionRefundReconciliationItemService itemService;

    public int reconcileReviews() {
        LocalDateTime afterRequestedAt = LocalDateTime.of(1970, 1, 1, 0, 0);
        UUID afterId = new UUID(0L, 0L);
        int reconciled = 0;
        while (true) {
            List<SubscriptionRepository.RefundReviewCandidate> candidates =
                    subscriptionRepository.findRefundReviewCandidatesAfter(
                            afterRequestedAt, afterId, BATCH_SIZE);
            if (candidates.isEmpty()) break;
            for (SubscriptionRepository.RefundReviewCandidate candidate : candidates) {
                try {
                    if (itemService.reconcile(candidate.getSubscriptionId())) reconciled++;
                } catch (RuntimeException exception) {
                    log.error("구독 환불 재조정 실패; 다음 구독을 계속 처리합니다: subscription_id={}",
                            candidate.getSubscriptionId(), exception);
                }
            }
            SubscriptionRepository.RefundReviewCandidate last = candidates.getLast();
            afterRequestedAt = last.getRequestedAt();
            afterId = last.getSubscriptionId();
            if (candidates.size() < BATCH_SIZE) break;
        }
        return reconciled;
    }
}
