package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.service.credit.CreditLedgerService;
import org.junit.jupiter.api.Test;

import java.time.*;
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
    void dispatcher_shouldContinueHealthyPeriodsAfterPoisonFailure() {
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        SubscriptionPeriodGrantItemService items = mock(SubscriptionPeriodGrantItemService.class);
        LocalDateTime now = LocalDateTime.of(2026, 7, 14, 10, 0);
        Clock clock = Clock.fixed(now.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(), ApplicationClockConfig.SEOUL_ZONE);
        UUID poison = UUID.randomUUID();
        UUID healthy = UUID.randomUUID();
        given(periods.findDueCandidateIds(now, SubscriptionPeriodGrantService.BATCH_SIZE))
                .willReturn(List.of(poison, healthy));
        given(items.grantIfDue(poison, now)).willThrow(new IllegalStateException("poison"));
        given(items.grantIfDue(healthy, now)).willReturn(true);
        SubscriptionPeriodGrantService service = new SubscriptionPeriodGrantService(periods, items, clock);

        assertThat(service.grantDuePeriods()).isEqualTo(1);
        verify(items).grantIfDue(poison, now);
        verify(items).grantIfDue(healthy, now);
    }

    @Test
    void itemFailure_shouldLeavePeriodScheduledForRequiresNewRetry() {
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        CreditLedgerService ledger = mock(CreditLedgerService.class);
        LocalDateTime now = LocalDateTime.of(2026, 7, 14, 10, 0);
        SubscriptionPeriod due = period(1);
        given(periods.findDueByIdForUpdateSkipLocked(due.getSubscriptionPeriodId(), now))
                .willReturn(Optional.of(due));
        given(ledger.grantPlan(any(), any(), anyInt(), any(), anyLong(), any()))
                .willThrow(new IllegalStateException("ledger failed"));
        SubscriptionPeriodGrantItemService service = new SubscriptionPeriodGrantItemService(periods, ledger);

        assertThatThrownBy(() -> service.grantIfDue(due.getSubscriptionPeriodId(), now))
                .isInstanceOf(IllegalStateException.class);
        assertThat(due.getStatus()).isEqualTo(SubscriptionPeriodStatus.SCHEDULED);
    }

    private SubscriptionPeriod period(int index) {
        LocalDateTime start = LocalDateTime.of(2026, 7, 1, 10, 0).plusMonths(index - 1L);
        return SubscriptionPeriod.builder()
                .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(UUID.randomUUID()).userId(UUID.randomUUID())
                .periodIndex(index).periodStartAt(start).periodEndAt(start.plusMonths(1))
                .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(7_000L).refundAmountKrw(6_900L).build();
    }
}
