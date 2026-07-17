package com.java.bukae.user.scheduler;

import com.java.bukae.user.service.account.AccountWithdrawalCleanupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class AccountWithdrawalCleanupScheduler {

    private final AccountWithdrawalCleanupService cleanupService;

    @Scheduled(fixedDelayString = "${app.account-withdrawal.cleanup-interval-ms:30000}")
    public void cleanupDueWithdrawals() {
        try {
            cleanupService.processDueBatch();
        } catch (RuntimeException exception) {
            log.warn("account withdrawal cleanup batch failed: type={}",
                    exception.getClass().getSimpleName());
        }
    }
}
