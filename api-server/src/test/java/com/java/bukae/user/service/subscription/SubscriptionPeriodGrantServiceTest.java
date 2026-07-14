package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.service.credit.CreditLedgerService;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

class SubscriptionPeriodGrantServiceTest {
    @Test
    void grantDuePeriods_shouldBackfillEveryLockedDuePeriodWithActualGrantTime() {
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        CreditLedgerService ledger = mock(CreditLedgerService.class);
        LocalDateTime now = LocalDateTime.of(2026, 7, 14, 10, 0);
        Clock clock = Clock.fixed(now.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(), ApplicationClockConfig.SEOUL_ZONE);
        List<SubscriptionPeriod> due = List.of(period(1), period(2), period(3));
        given(periods.findDueForUpdate(now, SubscriptionPeriodGrantService.BATCH_SIZE)).willReturn(due);
        SubscriptionPeriodGrantService service = new SubscriptionPeriodGrantService(periods, ledger, clock);

        assertThat(service.grantDuePeriods()).isEqualTo(3);

        assertThat(due).allSatisfy(period -> assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.GRANTED));
        verify(ledger, times(3)).grantPlan(any(), any(), anyInt(), any(), eq(7_000L), eq(now));
    }

    @Test
    void grantFailure_shouldLeavePeriodScheduledForTransactionalRetry() {
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        CreditLedgerService ledger = mock(CreditLedgerService.class);
        LocalDateTime now = LocalDateTime.of(2026, 7, 14, 10, 0);
        Clock clock = Clock.fixed(now.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(), ApplicationClockConfig.SEOUL_ZONE);
        SubscriptionPeriod due = period(1);
        given(periods.findDueForUpdate(now, SubscriptionPeriodGrantService.BATCH_SIZE)).willReturn(List.of(due));
        given(ledger.grantPlan(any(), any(), anyInt(), any(), anyLong(), any()))
                .willThrow(new IllegalStateException("ledger failed"));
        SubscriptionPeriodGrantService service = new SubscriptionPeriodGrantService(periods, ledger, clock);

        assertThatThrownBy(service::grantDuePeriods).isInstanceOf(IllegalStateException.class);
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
