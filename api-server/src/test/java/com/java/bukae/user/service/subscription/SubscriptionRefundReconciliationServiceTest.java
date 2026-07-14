package com.java.bukae.user.service.subscription;

import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class SubscriptionRefundReconciliationServiceTest {
    @Test
    void keysetDispatcher_shouldPagePastOneHundredPoisonReviews() {
        SubscriptionRepository repository = mock(SubscriptionRepository.class);
        SubscriptionRefundReconciliationItemService item = mock(SubscriptionRefundReconciliationItemService.class);
        List<SubscriptionRepository.RefundReviewCandidate> poison = new ArrayList<>();
        LocalDateTime base = LocalDateTime.of(2026, 7, 14, 10, 0);
        for (int index = 0; index < 100; index++) {
            poison.add(candidate(base.plusSeconds(index), UUID.randomUUID()));
        }
        var last = poison.getLast();
        var healthy = candidate(base.plusMinutes(3), UUID.randomUUID());
        given(repository.findRefundReviewCandidatesAfter(
                LocalDateTime.of(1970, 1, 1, 0, 0), new UUID(0L, 0L), 100)).willReturn(poison);
        given(repository.findRefundReviewCandidatesAfter(
                last.getRequestedAt(), last.getSubscriptionId(), 100)).willReturn(List.of(healthy));
        for (var candidate : poison) {
            given(item.reconcile(candidate.getSubscriptionId())).willThrow(new IllegalStateException("poison"));
        }
        given(item.reconcile(healthy.getSubscriptionId())).willReturn(true);

        assertThat(new SubscriptionRefundReconciliationService(repository, item).reconcileReviews()).isEqualTo(1);
    }

    private SubscriptionRepository.RefundReviewCandidate candidate(LocalDateTime at, UUID id) {
        var candidate = mock(SubscriptionRepository.RefundReviewCandidate.class);
        given(candidate.getRequestedAt()).willReturn(at);
        given(candidate.getSubscriptionId()).willReturn(id);
        return candidate;
    }
}
