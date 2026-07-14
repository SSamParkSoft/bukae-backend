package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.service.credit.CreditLedgerService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SubscriptionPeriodGrantService {
    static final int BATCH_SIZE = 100;

    private final SubscriptionPeriodRepository periodRepository;
    private final CreditLedgerService creditLedgerService;
    private final Clock applicationClock;

    @Transactional
    public int grantDuePeriods() {
        LocalDateTime now = LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
        List<SubscriptionPeriod> duePeriods = periodRepository.findDueForUpdate(now, BATCH_SIZE);
        for (SubscriptionPeriod period : duePeriods) {
            creditLedgerService.grantPlan(
                    period.getUserId(),
                    period.getSubscriptionId(),
                    period.getPeriodIndex(),
                    period.getSubscriptionPeriodId(),
                    period.getCreditAmount(),
                    now);
            period.markGranted();
        }
        return duePeriods.size();
    }
}
