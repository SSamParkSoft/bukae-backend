package com.java.bukae.user.entity.billing;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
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
@Table(name = "billing_payment_methods", indexes = {
        @Index(name = "idx_billing_payment_methods_user", columnList = "user_id"),
        @Index(name = "idx_billing_payment_methods_provider_status", columnList = "provider, status")
})
public class BillingPaymentMethod extends BaseTimeEntity {

    @Id
    @Column(name = "payment_method_id", nullable = false, columnDefinition = "uuid")
    private UUID paymentMethodId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Column(name = "checkout_session_id", columnDefinition = "uuid")
    private UUID checkoutSessionId;

    @Column(name = "provider", nullable = false, length = 30)
    private String provider;

    @Column(name = "customer_key", nullable = false, length = 64)
    private String customerKey;

    @Column(name = "billing_key_ciphertext", nullable = false, columnDefinition = "text")
    private String billingKeyCiphertext;

    @Column(name = "encryption_key_version", nullable = false)
    private Integer encryptionKeyVersion;

    @Column(name = "status", nullable = false, length = 30)
    private String status;

    @Column(name = "card_company", length = 80)
    private String cardCompany;

    @Column(name = "card_number_masked", length = 40)
    private String cardNumberMasked;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "registered_at", nullable = false)
    private LocalDateTime registeredAt;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @Version
    @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;

    public void disable(LocalDateTime at) {
        active = false;
        status = "DISABLED";
        deletedAt = null;
    }

    public void delete(LocalDateTime at) {
        active = false;
        status = "DELETED";
        deletedAt = at;
    }
}
