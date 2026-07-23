package com.java.bukae.user.entity.billing;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "billing_renewal_attempts",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_billing_renewal_attempts_provider_order_id",
                        columnNames = "provider_order_id"),
                @UniqueConstraint(name = "uk_billing_renewal_attempts_logical_attempt",
                        columnNames = {"logical_renewal_key", "attempt_number"})
        },
        indexes = {
                @Index(name = "idx_billing_renewal_attempts_due_status",
                        columnList = "status, original_due_at, retry_at")
        })
public class BillingRenewalAttempt extends BaseTimeEntity {

    @Id
    @Column(name = "renewal_attempt_id", nullable = false, columnDefinition = "uuid")
    private UUID renewalAttemptId;

    @Column(name = "source_subscription_id", nullable = false, columnDefinition = "uuid")
    private UUID sourceSubscriptionId;

    @Column(name = "payment_method_id", nullable = false, columnDefinition = "uuid")
    private UUID paymentMethodId;

    @Column(name = "logical_renewal_key", nullable = false, length = 200)
    private String logicalRenewalKey;

    @Column(name = "attempt_number", nullable = false)
    private Integer attemptNumber;

    @Column(name = "provider_order_id", nullable = false, length = 64)
    private String providerOrderId;

    @Column(name = "original_due_at", nullable = false)
    private LocalDateTime originalDueAt;

    @Column(name = "retry_at")
    private LocalDateTime retryAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private BillingRenewalAttemptStatus status;

    @Column(name = "failure_category", length = 30)
    private String failureCategory;

    @Column(name = "failure_code", length = 100)
    private String failureCode;

    @Column(name = "payment_transaction_id", columnDefinition = "uuid")
    private UUID paymentTransactionId;

    @Version
    @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;

    public void markProcessing() {
        if (status != BillingRenewalAttemptStatus.PENDING) {
            throw new IllegalStateException("only pending renewal attempts can be claimed");
        }
        status = BillingRenewalAttemptStatus.PROCESSING;
    }

    public void markSucceeded(UUID transactionId) {
        if (status != BillingRenewalAttemptStatus.PROCESSING) {
            throw new IllegalStateException("processing renewal attempt is required");
        }
        status = BillingRenewalAttemptStatus.SUCCEEDED;
        paymentTransactionId = transactionId;
    }

    public void reconcilePaid(UUID transactionId) {
        if (status == BillingRenewalAttemptStatus.SUCCEEDED) {
            if (paymentTransactionId == null) paymentTransactionId = transactionId;
            return;
        }
        if (status != BillingRenewalAttemptStatus.PENDING
                && status != BillingRenewalAttemptStatus.PROCESSING) {
            throw new IllegalStateException("only an open renewal attempt can reconcile a paid transaction");
        }
        status = BillingRenewalAttemptStatus.SUCCEEDED;
        paymentTransactionId = transactionId;
    }

    public void markFailed(String category, String code, LocalDateTime nextRetryAt) {
        if (status != BillingRenewalAttemptStatus.PROCESSING) {
            throw new IllegalStateException("processing renewal attempt is required");
        }
        status = BillingRenewalAttemptStatus.FAILED;
        failureCategory = category;
        failureCode = code;
        retryAt = nextRetryAt;
    }

    public void markReviewRequired(String category, String code) {
        if (status == BillingRenewalAttemptStatus.SUCCEEDED
                || status == BillingRenewalAttemptStatus.FAILED) {
            return;
        }
        status = BillingRenewalAttemptStatus.REVIEW_REQUIRED;
        failureCategory = category;
        failureCode = code;
    }
}
