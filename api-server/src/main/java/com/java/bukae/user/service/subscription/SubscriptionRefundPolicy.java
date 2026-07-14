package com.java.bukae.user.service.subscription;

import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

@Component
public class SubscriptionRefundPolicy {
    public Decision calculate(
            List<SubscriptionPeriod> periods,
            LocalDateTime now,
            Predicate<SubscriptionPeriod> hasCommittedUsage) {
        List<SubscriptionPeriod> refundable = periods.stream()
                .filter(period -> period.getPeriodEndAt().isAfter(now))
                .filter(period -> period.getStatus() != SubscriptionPeriodStatus.USED
                        && period.getStatus() != SubscriptionPeriodStatus.REFUNDED)
                .filter(period -> !hasCommittedUsage.test(period))
                .toList();
        long amountKrw = refundable.stream().mapToLong(SubscriptionPeriod::getRefundAmountKrw).sum();
        return new Decision(refundable, amountKrw);
    }

    public record Decision(List<SubscriptionPeriod> periods, long amountKrw) {
        public List<UUID> periodIds() {
            return periods.stream().map(SubscriptionPeriod::getSubscriptionPeriodId).toList();
        }
    }
}
