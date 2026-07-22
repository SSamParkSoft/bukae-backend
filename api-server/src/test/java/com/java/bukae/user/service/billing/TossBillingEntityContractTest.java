package com.java.bukae.user.service.billing;

import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TossBillingEntityContractTest {

    @Test
    void lifecycleEnums_matchApprovedProviderStateContracts() {
        assertThat(EnumSet.allOf(BillingCheckoutStatus.class))
                .containsExactly(BillingCheckoutStatus.CREATED,
                        BillingCheckoutStatus.AUTHENTICATED,
                        BillingCheckoutStatus.CONFIRMING,
                        BillingCheckoutStatus.PAID,
                        BillingCheckoutStatus.FAILED,
                        BillingCheckoutStatus.REVIEW_REQUIRED,
                        BillingCheckoutStatus.EXPIRED);
        assertThat(EnumSet.allOf(BillingFlow.class))
                .containsExactly(BillingFlow.BILLING_AUTH, BillingFlow.ONE_TIME_PAYMENT);
        assertThat(EnumSet.allOf(BillingRenewalAttemptStatus.class))
                .containsExactly(BillingRenewalAttemptStatus.PENDING,
                        BillingRenewalAttemptStatus.PROCESSING,
                        BillingRenewalAttemptStatus.SUCCEEDED,
                        BillingRenewalAttemptStatus.FAILED,
                        BillingRenewalAttemptStatus.REVIEW_REQUIRED);
    }

    @Test
    void paymentMethod_disableKeepsDeletedAtNullAndDeleteSetsIt() {
        LocalDateTime disabledAt = LocalDateTime.of(2026, 7, 22, 17, 0);
        BillingPaymentMethod method = BillingPaymentMethod.builder()
                .paymentMethodId(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .provider("TOSS")
                .customerKey("customer")
                .billingKeyCiphertext("ciphertext")
                .encryptionKeyVersion(1)
                .status("ACTIVE")
                .active(true)
                .registeredAt(disabledAt)
                .build();

        method.disable(disabledAt);

        assertThat(method.isActive()).isFalse();
        assertThat(method.getStatus()).isEqualTo("DISABLED");
        assertThat(method.getDeletedAt()).isNull();

        method.delete(disabledAt);

        assertThat(method.isActive()).isFalse();
        assertThat(method.getStatus()).isEqualTo("DELETED");
        assertThat(method.getDeletedAt()).isEqualTo(disabledAt);
    }
}
