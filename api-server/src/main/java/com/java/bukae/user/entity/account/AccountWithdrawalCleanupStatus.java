package com.java.bukae.user.entity.account;

public enum AccountWithdrawalCleanupStatus {
    PENDING,
    PROCESSING,
    RETRYABLE_FAILED,
    REVIEW_REQUIRED,
    COMPLETED
}
