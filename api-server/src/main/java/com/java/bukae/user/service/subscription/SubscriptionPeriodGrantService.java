package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionPeriodGrantService {
    static final int BATCH_SIZE = 100;

    private final SubscriptionPeriodRepository periodRepository;
    private final SubscriptionPeriodGrantItemService itemService;
    private final Clock applicationClock;

    public int grantDuePeriods() {
        LocalDateTime now = LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
        int granted = 0;
        for (UUID periodId : periodRepository.findDueCandidateIds(now, BATCH_SIZE)) {
            try {
                if (itemService.grantIfDue(periodId, now)) granted++;
            } catch (RuntimeException exception) {
                log.error("구독 회차 크레딧 지급 실패; 다음 회차를 계속 처리합니다: period_id={}", periodId, exception);
            }
        }
        return granted;
    }
}
