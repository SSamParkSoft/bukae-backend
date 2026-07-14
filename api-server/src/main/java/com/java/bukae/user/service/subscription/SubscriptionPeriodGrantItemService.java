package com.java.bukae.user.service.subscription;

import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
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
    private final CreditLedgerService creditLedgerService;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean grantIfDue(UUID periodId, LocalDateTime now) {
        SubscriptionPeriod period = periodRepository.findDueByIdForUpdateSkipLocked(periodId, now).orElse(null);
        if (period == null) return false;
        creditLedgerService.grantPlan(
                period.getUserId(), period.getSubscriptionId(), period.getPeriodIndex(),
                period.getSubscriptionPeriodId(), period.getCreditAmount(), now);
        period.markGranted();
        return true;
    }
}
