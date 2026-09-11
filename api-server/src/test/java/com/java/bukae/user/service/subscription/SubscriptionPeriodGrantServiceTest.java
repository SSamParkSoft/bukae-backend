package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.credit.CreditLedgerService;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

class SubscriptionPeriodGrantServiceTest {
    @Test
    void dispatcher_shouldPagePastOneHundredPoisonCandidatesAndGrantHealthyTail() {
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        SubscriptionPeriodGrantItemService items = mock(SubscriptionPeriodGrantItemService.class);
        LocalDateTime now = LocalDateTime.of(2026, 7, 14, 10, 0);
        Clock clock = Clock.fixed(now.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(), ApplicationClockConfig.SEOUL_ZONE);
        List<SubscriptionPeriodRepository.DuePeriodCandidate> poison = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            poison.add(candidate(now.minusDays(2).plusSeconds(index), UUID.randomUUID()));
        }
        SubscriptionPeriodRepository.DuePeriodCandidate lastPoison = poison.getLast();
        SubscriptionPeriodRepository.DuePeriodCandidate healthy = candidate(now.minusDays(1), UUID.randomUUID());
        given(periods.findDueCandidatesAfter(now, LocalDateTime.of(1970, 1, 1, 0, 0), new UUID(0L, 0L), 100))
                .willReturn(poison);
        given(periods.findDueCandidatesAfter(now, lastPoison.getDueAt(), lastPoison.getPeriodId(), 100))
                .willReturn(List.of(healthy));
        for (SubscriptionPeriodRepository.DuePeriodCandidate candidate : poison) {
            given(items.grantIfDue(candidate.getPeriodId(), now)).willThrow(new IllegalStateException("poison"));
        }
        given(items.grantIfDue(healthy.getPeriodId(), now)).willReturn(true);
        SubscriptionPeriodGrantService service = new SubscriptionPeriodGrantService(periods, items, clock);

        assertThat(service.grantDuePeriods()).isEqualTo(1);
        verify(items).grantIfDue(healthy.getPeriodId(), now);
    }

    @Test
    void itemFailure_shouldLeavePeriodScheduledForRequiresNewRetry() {
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        CreditLedgerService ledger = mock(CreditLedgerService.class);
        LocalDateTime now = LocalDateTime.of(2026, 7, 14, 10, 0);
        SubscriptionPeriod due = period(1);
        Subscription subscription = subscription(due.getSubscriptionId(), due.getUserId(), now.minusDays(1), now.plusMonths(1));
        given(periods.findSubscriptionIdByPeriodId(due.getSubscriptionPeriodId()))
                .willReturn(Optional.of(due.getSubscriptionId()));
        given(subscriptions.findByIdForUpdate(due.getSubscriptionId())).willReturn(Optional.of(subscription));
        given(periods.findByIdForUpdateSkipLocked(due.getSubscriptionPeriodId())).willReturn(Optional.of(due));
        given(ledger.grantPlan(any(), any(), anyInt(), any(), anyLong(), any(), any()))
                .willThrow(new IllegalStateException("ledger failed"));
        SubscriptionPeriodGrantItemService service = new SubscriptionPeriodGrantItemService(periods, subscriptions, ledger);

        assertThatThrownBy(() -> service.grantIfDue(due.getSubscriptionPeriodId(), now))
                .isInstanceOf(IllegalStateException.class);
        assertThat(due.getStatus()).isEqualTo(SubscriptionPeriodStatus.SCHEDULED);
    }

    private SubscriptionPeriodRepository.DuePeriodCandidate candidate(LocalDateTime dueAt, UUID periodId) {
        SubscriptionPeriodRepository.DuePeriodCandidate candidate = mock(SubscriptionPeriodRepository.DuePeriodCandidate.class);
        given(candidate.getDueAt()).willReturn(dueAt);
        given(candidate.getPeriodId()).willReturn(periodId);
        return candidate;
    }

    private SubscriptionPeriod period(int index) {
        LocalDateTime start = LocalDateTime.of(2026, 7, 1, 10, 0).plusMonths(index - 1L);
        return SubscriptionPeriod.builder()
                .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(UUID.randomUUID()).userId(UUID.randomUUID())
                .periodIndex(index).periodStartAt(start).periodEndAt(start.plusMonths(1))
                .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(7_000L).refundAmountKrw(6_900L).build();
    }

    private Subscription subscription(UUID id, UUID userId, LocalDateTime start, LocalDateTime end) {
        return Subscription.builder().subscriptionId(id).userId(userId).productCode(ProductCode.PRO_MONTHLY)
                .status(SubscriptionStatus.ACTIVE).serviceStartAt(start).serviceEndAt(end)
                .totalPriceKrw(13_800L).monthlyCredits(7_000L).termMonths(1).periodCount(1)
                .refundPerPeriodKrw(13_800L).policyVersion("v1").build();
    }
}
