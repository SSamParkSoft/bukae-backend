package com.java.bukae.user.entity.purchase;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TopUpPurchaseTest {

    @Test
    void providerPaidConflict_shouldMoveFailedToReviewAndRemainIdempotent() {
        TopUpPurchase purchase = purchase(TopUpPurchaseStatus.CREATED);
        purchase.markFailed();
        LocalDateTime paidAt = LocalDateTime.of(2026, 7, 14, 12, 0);

        purchase.markProviderPaidConflict(paidAt, "PROVIDER_PAID_FROM_FAILED");
        purchase.markProviderPaidConflict(paidAt.plusMinutes(1), "PROVIDER_PAID_FROM_REVIEW_REQUIRED");

        assertThat(purchase.getStatus()).isEqualTo(TopUpPurchaseStatus.REVIEW_REQUIRED);
        assertThat(purchase.getPaidAt()).isEqualTo(paidAt);
        assertThat(purchase.getReviewReason()).isEqualTo("PROVIDER_PAID_FROM_FAILED");
    }

    @Test
    void providerPaidConflict_shouldPreserveRefundTerminalAndPendingStates() {
        LocalDateTime paidAt = LocalDateTime.of(2026, 7, 14, 12, 0);
        TopUpPurchase pending = purchase(TopUpPurchaseStatus.PAID);
        pending.markRefundPending(paidAt.plusMinutes(1));
        TopUpPurchase refunded = purchase(TopUpPurchaseStatus.REFUNDED);

        pending.markProviderPaidConflict(paidAt.plusMinutes(2), "PROVIDER_PAID_FROM_REFUND_PENDING");
        refunded.markProviderPaidConflict(paidAt.plusMinutes(2), "PROVIDER_PAID_FROM_REFUNDED");

        assertThat(pending.getStatus()).isEqualTo(TopUpPurchaseStatus.REFUND_PENDING);
        assertThat(pending.getRefundAttemptId()).isNotNull();
        assertThat(pending.getReviewReason()).isEqualTo("PROVIDER_PAID_FROM_REFUND_PENDING");
        assertThat(refunded.getStatus()).isEqualTo(TopUpPurchaseStatus.REFUNDED);
        assertThat(refunded.getReviewReason()).isEqualTo("PROVIDER_PAID_FROM_REFUNDED");
    }

    private TopUpPurchase purchase(TopUpPurchaseStatus status) {
        return TopUpPurchase.builder()
                .purchaseId(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .qualifyingSubscriptionId(UUID.randomUUID())
                .status(status)
                .policyVersion("v1")
                .priceKrw(10_000L)
                .creditAmount(7_000L)
                .idempotencyKey("test:" + UUID.randomUUID())
                .build();
    }
}
