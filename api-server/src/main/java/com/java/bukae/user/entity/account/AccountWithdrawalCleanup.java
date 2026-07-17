package com.java.bukae.user.entity.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "account_withdrawal_cleanups",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_account_withdrawal_cleanups_user",
                columnNames = "user_id"),
        indexes = @Index(
                name = "idx_account_withdrawal_cleanups_due",
                columnList = "status, next_attempt_at, cleanup_id"))
public class AccountWithdrawalCleanup {

    @Id
    @Column(name = "cleanup_id", nullable = false, columnDefinition = "uuid")
    private UUID cleanupId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private AccountWithdrawalCleanupStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "processing_started_at")
    private Instant processingStartedAt;

    @Column(name = "claim_token", columnDefinition = "uuid")
    private UUID claimToken;

    @Column(name = "last_error", columnDefinition = "text")
    private String lastError;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public void claim(UUID token, Instant now) {
        this.status = AccountWithdrawalCleanupStatus.PROCESSING;
        this.claimToken = token;
        this.processingStartedAt = now;
        this.attempts += 1;
        this.updatedAt = now;
        this.lastError = null;
    }

    public void complete(Instant now) {
        this.status = AccountWithdrawalCleanupStatus.COMPLETED;
        this.claimToken = null;
        this.processingStartedAt = null;
        this.completedAt = now;
        this.updatedAt = now;
        this.lastError = null;
    }

    public void retry(Instant now, Instant nextAttemptAt, String error) {
        this.status = AccountWithdrawalCleanupStatus.RETRYABLE_FAILED;
        this.claimToken = null;
        this.processingStartedAt = null;
        this.nextAttemptAt = nextAttemptAt;
        this.updatedAt = now;
        this.lastError = error;
    }

    public void reviewRequired(Instant now, String error) {
        this.status = AccountWithdrawalCleanupStatus.REVIEW_REQUIRED;
        this.claimToken = null;
        this.processingStartedAt = null;
        this.updatedAt = now;
        this.lastError = error;
    }
}
