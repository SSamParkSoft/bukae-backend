package com.java.bukae.user.repository.billing;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Import(JpaConfig.class)
class PaymentTransactionRepositoryTest {
    @Autowired
    private PaymentTransactionRepository repository;

    @Test
    void listIncludesOneTimeTransactionsWithoutAProSubscriptionLink() {
        UUID userId = UUID.randomUUID();
        PaymentTransaction linked = payment(userId, UUID.randomUUID());
        PaymentTransaction unlinked = payment(userId, null);
        repository.saveAllAndFlush(List.of(unlinked, linked));

        Page<PaymentTransaction> result = repository
                .findByUserIdOrderByCreatedAtDescPaymentTransactionIdDesc(
                        userId, PageRequest.of(0, 20));

        assertThat(result.getContent())
                .extracting(PaymentTransaction::getPaymentTransactionId)
                .containsExactlyInAnyOrder(linked.getPaymentTransactionId(), unlinked.getPaymentTransactionId());
        assertThat(result.getTotalElements()).isEqualTo(2);
    }

    private PaymentTransaction payment(UUID userId, UUID subscriptionId) {
        return PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID())
                .userId(userId)
                .productCode(subscriptionId == null ? BillingProductCode.SERVICE_PASS_7000 : BillingProductCode.PRO_MONTHLY)
                .status(PaymentTransactionStatus.PAID)
                .paymentOrigin(PaymentOrigin.MANUAL_TEST)
                .amountKrw(13_800L)
                .currency("KRW")
                .idempotencyKey(UUID.randomUUID().toString())
                .subscriptionId(subscriptionId)
                .topUpPurchaseId(subscriptionId == null ? UUID.randomUUID() : null)
                .statusChangedAt(LocalDateTime.of(2026, 7, 15, 12, 30))
                .build();
    }
}
