package com.java.bukae.user.service.subscription;

import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionRefundPolicyTest {
    private final SubscriptionRefundPolicy policy = new SubscriptionRefundPolicy();

    @Test
    void monthTwoWithPastAndCurrentUsed_shouldRefundFourFuturePeriods() {
        LocalDateTime start = LocalDateTime.of(2026, 1, 1, 0, 0);
        List<SubscriptionPeriod> periods = periods(start);
        periods.get(0).markUsed(start.plusDays(1));
        periods.get(1).markUsed(start.plusMonths(1).plusDays(1));

        var decision = policy.calculate(periods, start.plusMonths(1).plusDays(2), period -> false);

        assertThat(decision.periods()).extracting(SubscriptionPeriod::getPeriodIndex)
                .containsExactly(3, 4, 5, 6);
        assertThat(decision.amountKrw()).isEqualTo(27_600L);
    }

    @Test
    void pastUnusedAndCommittedCurrent_shouldNotBeRefundable() {
        LocalDateTime start = LocalDateTime.of(2026, 1, 1, 0, 0);
        List<SubscriptionPeriod> periods = periods(start);

        var decision = policy.calculate(periods, start.plusMonths(1).plusDays(2),
                period -> period.getPeriodIndex() == 2);

        assertThat(decision.periods()).extracting(SubscriptionPeriod::getPeriodIndex)
                .containsExactly(3, 4, 5, 6);
        assertThat(decision.amountKrw()).isEqualTo(27_600L);
    }

    private List<SubscriptionPeriod> periods(LocalDateTime start) {
        List<SubscriptionPeriod> periods = new ArrayList<>();
        for (int index = 1; index <= 6; index++) {
            periods.add(SubscriptionPeriod.builder()
                    .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(UUID.randomUUID()).userId(UUID.randomUUID())
                    .periodIndex(index).periodStartAt(start.plusMonths(index - 1L)).periodEndAt(start.plusMonths(index))
                    .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(7_000L).refundAmountKrw(6_900L).build());
        }
        return periods;
    }
}
