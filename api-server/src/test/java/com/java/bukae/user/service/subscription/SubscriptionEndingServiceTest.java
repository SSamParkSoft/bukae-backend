package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class SubscriptionEndingServiceTest {
    @Test
    void endingRechecksGiftBoundaryAfterLockingTheSubscription() {
        SubscriptionRepository repository = mock(SubscriptionRepository.class);
        SubscriptionEndingItemService item = new SubscriptionEndingItemService(repository);
        UUID subscriptionId = UUID.randomUUID();
        LocalDateTime paidEnd = LocalDateTime.of(2026, 7, 14, 10, 0);
        LocalDateTime giftEnd = paidEnd.plusDays(30);
        Subscription subscription = Subscription.builder().subscriptionId(subscriptionId)
                .status(SubscriptionStatus.CANCEL_SCHEDULED).serviceEndAt(paidEnd).build();
        subscription.deferRenewalUntil(giftEnd);
        given(repository.findByIdForUpdate(subscriptionId)).willReturn(Optional.of(subscription));

        assertThat(item.endGiftIfDue(subscriptionId, giftEnd.minusSeconds(1))).isFalse();
        assertThat(subscription.getStatus()).isEqualTo(SubscriptionStatus.CANCEL_SCHEDULED);
        assertThat(item.endGiftIfDue(subscriptionId, giftEnd)).isTrue();
        assertThat(subscription.getEndedAt()).isEqualTo(giftEnd);
        assertThat(subscription.getServiceEndAt()).isEqualTo(paidEnd);
    }

    @Test
    void keysetDispatcher_shouldPagePastOneHundredPoisonSubscriptions() {
        SubscriptionRepository repository = mock(SubscriptionRepository.class);
        SubscriptionEndingItemService item = mock(SubscriptionEndingItemService.class);
        LocalDateTime now = LocalDateTime.of(2026, 7, 14, 10, 0);
        List<SubscriptionRepository.EndingCandidate> poison = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            poison.add(candidate(now.minusDays(2).plusSeconds(index), UUID.randomUUID()));
        }
        SubscriptionRepository.EndingCandidate last = poison.getLast();
        SubscriptionRepository.EndingCandidate healthy = candidate(now.minusDays(1), UUID.randomUUID());
        given(repository.findGiftEndingCandidatesAfter(
                now, LocalDateTime.of(1970, 1, 1, 0, 0), new UUID(0L, 0L), 100)).willReturn(poison);
        given(repository.findGiftEndingCandidatesAfter(
                now, last.getEffectiveServiceEndAt(), last.getSubscriptionId(), 100)).willReturn(List.of(healthy));
        for (SubscriptionRepository.EndingCandidate candidate : poison) {
            given(item.endGiftIfDue(candidate.getSubscriptionId(), now)).willThrow(new IllegalStateException("poison"));
        }
        given(item.endGiftIfDue(healthy.getSubscriptionId(), now)).willReturn(true);
        Clock clock = Clock.fixed(now.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(),
                ApplicationClockConfig.SEOUL_ZONE);

        int ended = new SubscriptionEndingService(repository, item, clock).endDueGiftDeferredSubscriptions();

        assertThat(ended).isEqualTo(1);
    }

    private SubscriptionRepository.EndingCandidate candidate(LocalDateTime endAt, UUID id) {
        SubscriptionRepository.EndingCandidate candidate = mock(SubscriptionRepository.EndingCandidate.class);
        given(candidate.getEffectiveServiceEndAt()).willReturn(endAt);
        given(candidate.getSubscriptionId()).willReturn(id);
        return candidate;
    }
}
