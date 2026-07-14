package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class SubscriptionEndingServiceTest {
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
        given(repository.findEndingCandidatesAfter(
                now, LocalDateTime.of(1970, 1, 1, 0, 0), new UUID(0L, 0L), 100)).willReturn(poison);
        given(repository.findEndingCandidatesAfter(
                now, last.getServiceEndAt(), last.getSubscriptionId(), 100)).willReturn(List.of(healthy));
        for (SubscriptionRepository.EndingCandidate candidate : poison) {
            given(item.endIfDue(candidate.getSubscriptionId(), now)).willThrow(new IllegalStateException("poison"));
        }
        given(item.endIfDue(healthy.getSubscriptionId(), now)).willReturn(true);
        Clock clock = Clock.fixed(now.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(),
                ApplicationClockConfig.SEOUL_ZONE);

        int ended = new SubscriptionEndingService(repository, item, clock).endDueSubscriptions();

        assertThat(ended).isEqualTo(1);
    }

    private SubscriptionRepository.EndingCandidate candidate(LocalDateTime endAt, UUID id) {
        SubscriptionRepository.EndingCandidate candidate = mock(SubscriptionRepository.EndingCandidate.class);
        given(candidate.getServiceEndAt()).willReturn(endAt);
        given(candidate.getSubscriptionId()).willReturn(id);
        return candidate;
    }
}
