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
@Table(name = "billing_checkout_sessions",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_billing_checkout_sessions_user_idempotency",
                        columnNames = {"user_id", "idempotency_key"}),
                @UniqueConstraint(name = "uk_billing_checkout_sessions_provider_order_id",
                        columnNames = "provider_order_id")
        },
        indexes = {
                @Index(name = "idx_billing_checkout_sessions_user_status", columnList = "user_id, status"),
                @Index(name = "idx_billing_checkout_sessions_expires_at", columnList = "expires_at")
        })
public class BillingCheckoutSession extends BaseTimeEntity {

    @Id
    @Column(name = "checkout_session_id", nullable = false, columnDefinition = "uuid")
    private UUID checkoutSessionId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_code", nullable = false, length = 30)
    private BillingProductCode productCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "flow", nullable = false, length = 30)
    private BillingFlow flow;

    @Column(name = "provider", nullable = false, length = 30)
    private String provider;

    @Column(name = "customer_key", nullable = false, length = 64)
    private String customerKey;

    @Column(name = "provider_order_id", length = 64)
    private String providerOrderId;

    @Column(name = "amount_krw", nullable = false)
    private Long amountKrw;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "idempotency_key", nullable = false, length = 200)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private BillingCheckoutStatus status;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "failure_code", length = 100)
    private String failureCode;

    @Version
    @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;

    public void attachProviderOrderId(String orderId) {
        if (orderId == null || orderId.isBlank()) {
            throw new IllegalArgumentException("provider order id must not be blank");
        }
        if (providerOrderId != null && !providerOrderId.equals(orderId)) {
            throw new IllegalStateException("checkout session already has a different provider order id");
        }
        providerOrderId = orderId;
    }

    public void markAuthenticated() {
        if (status == BillingCheckoutStatus.AUTHENTICATED) return;
        if (status != BillingCheckoutStatus.CREATED && status != BillingCheckoutStatus.CONFIRMING) {
            throw new IllegalStateException("checkout session is not authenticatable");
        }
        status = BillingCheckoutStatus.AUTHENTICATED;
    }

    public void beginConfirm() {
        if (status != BillingCheckoutStatus.CREATED && status != BillingCheckoutStatus.AUTHENTICATED) {
            throw new IllegalStateException("checkout session is not confirmable");
        }
        status = BillingCheckoutStatus.CONFIRMING;
    }

    public void markPaid() {
        if (status == BillingCheckoutStatus.PAID) return;
        if (status != BillingCheckoutStatus.CONFIRMING) {
            throw new IllegalStateException("confirming checkout session is required");
        }
        status = BillingCheckoutStatus.PAID;
    }

    public void markFailed(String code) {
        if (status == BillingCheckoutStatus.PAID) {
            throw new IllegalStateException("paid checkout session cannot fail");
        }
        status = BillingCheckoutStatus.FAILED;
        failureCode = code == null || code.isBlank() ? "PAYMENT_FAILED" : code;
    }

    public void markReviewRequired(String code) {
        if (status == BillingCheckoutStatus.PAID) {
            throw new IllegalStateException("paid checkout session cannot require review");
        }
        status = BillingCheckoutStatus.REVIEW_REQUIRED;
        failureCode = code == null || code.isBlank() ? "BILLING_REVIEW_REQUIRED" : code;
    }

    public void expire() {
        if (status == BillingCheckoutStatus.PAID) return;
        status = BillingCheckoutStatus.EXPIRED;
    }

    private void requireStatus(BillingCheckoutStatus expected) {
        if (status != expected) {
            throw new IllegalStateException("unexpected checkout session status: " + status);
        }
    }
}
