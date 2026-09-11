package com.java.bukae.user.service.subscription;

import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.credit.CreditLedgerService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionPeriodGrantItemService {
    private final SubscriptionPeriodRepository periodRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final CreditLedgerService creditLedgerService;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean grantIfDue(UUID periodId, LocalDateTime now) {
        UUID subscriptionId = periodRepository.findSubscriptionIdByPeriodId(periodId).orElse(null);
        if (subscriptionId == null) return false;
        Subscription subscription = subscriptionRepository.findByIdForUpdate(subscriptionId).orElse(null);
        if (subscription == null) return false;
        SubscriptionPeriod period = periodRepository.findByIdForUpdateSkipLocked(periodId).orElse(null);
        if (!isEligible(subscription, period, now)) return false;
        creditLedgerService.grantPlan(
                period.getUserId(), period.getSubscriptionId(), period.getPeriodIndex(),
                period.getSubscriptionPeriodId(), period.getCreditAmount(), period.getPeriodEndAt(), now);
        period.markGranted(now);
        return true;
    }

    private boolean isEligible(Subscription subscription, SubscriptionPeriod period, LocalDateTime now) {
        return period != null
                && period.getSubscriptionId().equals(subscription.getSubscriptionId())
                && (period.getStatus() == SubscriptionPeriodStatus.SCHEDULED
                    || period.getStatus() == SubscriptionPeriodStatus.USED)
                && period.getGrantedAt() == null
                && !period.getPeriodStartAt().isAfter(now)
                && period.getPeriodStartAt().isBefore(subscription.getServiceEndAt())
                && subscription.getStatus() != SubscriptionStatus.REFUNDED;
    }
}
