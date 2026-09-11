package com.java.bukae.user.service.billing;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.billing.BillingRefundStatus;
import com.java.bukae.user.dto.billing.BillingTransactionDetailResponse;
import com.java.bukae.user.dto.billing.BillingTransactionPageResponse;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionRefundProviderStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class BillingTransactionQueryServiceTest {
    @Mock
    private PaymentTransactionRepository transactions;
    @Mock
    private SubscriptionRepository subscriptions;
    @Mock
    private TopUpPurchaseRepository topUpPurchases;
    @InjectMocks
    private BillingTransactionQueryService service;

    @Test
    void returnsNewestTransactionsForAuthenticatedOwner() {
        UUID userId = UUID.randomUUID();
        PaymentTransaction payment = paidTransaction(userId, PaymentOrigin.MANUAL_TEST, null);
        UUID purchaseId = UUID.randomUUID();
        PaymentTransaction topUpPayment = PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID()).userId(userId)
                .productCode(BillingProductCode.SERVICE_PASS_7000)
                .status(PaymentTransactionStatus.PAID).amountKrw(9_900L)
                .idempotencyKey("service-pass-list").topUpPurchaseId(purchaseId)
                .paymentOrigin(PaymentOrigin.PG).currency("KRW")
                .statusChangedAt(LocalDateTime.of(2026, 9, 11, 12, 30)).build();
        given(transactions.findByUserIdOrderByCreatedAtDescPaymentTransactionIdDesc(
                eq(userId), any(PageRequest.class)))
                .willReturn(new PageImpl<>(List.of(payment, topUpPayment), PageRequest.of(0, 20), 2));
        TopUpPurchase topUp = TopUpPurchase.builder()
                .purchaseId(purchaseId).userId(userId).status(TopUpPurchaseStatus.REFUNDED)
                .policyVersion("v1").priceKrw(9_900L).creditAmount(7_000L)
                .idempotencyKey("purchase-list").build();
        given(topUpPurchases.findAllByPurchaseIdInAndUserId(List.of(purchaseId), userId)).willReturn(List.of(topUp));

        BillingTransactionPageResponse response = service.getTransactions(userId, 0, 20);

        assertThat(response.items()).hasSize(2);
        assertThat(response.items().getFirst().currency()).isEqualTo("KRW");
        assertThat(response.items().getFirst().testPayment()).isTrue();
        assertThat(response.items().get(1).testPayment()).isFalse();
        assertThat(response.items().get(1).productCode()).isEqualTo(BillingProductCode.SERVICE_PASS_7000);
        assertThat(response.items().get(1).status()).isEqualTo(PaymentTransactionStatus.REFUNDED);
        verify(topUpPurchases).findAllByPurchaseIdInAndUserId(List.of(purchaseId), userId);
    }

    @Test
    void returnsDetailWithRefundProjectionAndOnlyVerifiedHttpsReceipt() {
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        PaymentTransaction payment = paidTransaction(
                userId, PaymentOrigin.PG, "https://pg.example/receipt/abc");
        Subscription subscription = Subscription.builder()
                .subscriptionId(subscriptionId)
                .userId(userId)
                .productCode(ProductCode.PRO_SIX_MONTH)
                .status(SubscriptionStatus.REVIEW_REQUIRED)
                .serviceStartAt(LocalDateTime.of(2026, 7, 15, 12, 30))
                .serviceEndAt(LocalDateTime.of(2027, 1, 15, 12, 30))
                .totalPriceKrw(41_400L)
                .monthlyCredits(7_000L)
                .termMonths(6)
                .periodCount(6)
                .refundPerPeriodKrw(6_900L)
                .policyVersion("v1")
                .refundAttemptId(UUID.randomUUID())
                .refundAmountKrw(6_900L)
                .refundProviderStatus(SubscriptionRefundProviderStatus.SUCCEEDED)
                .build();
        payment = PaymentTransaction.builder()
                .paymentTransactionId(paymentId)
                .userId(userId)
                .productCode(BillingProductCode.PRO_SIX_MONTH)
                .status(PaymentTransactionStatus.PAID)
                .amountKrw(41_400L)
                .idempotencyKey("test-key")
                .subscriptionId(subscriptionId)
                .paymentOrigin(PaymentOrigin.PG)
                .currency("KRW")
                .receiptUrl("https://pg.example/receipt/abc")
                .statusChangedAt(LocalDateTime.of(2026, 7, 15, 12, 30))
                .build();
        given(transactions.findByPaymentTransactionIdAndUserId(paymentId, userId))
                .willReturn(Optional.of(payment));
        given(subscriptions.findById(subscriptionId)).willReturn(Optional.of(subscription));

        BillingTransactionDetailResponse response = service.getTransaction(userId, paymentId);

        assertThat(response.displayReference()).isEqualTo("BKA-" + paymentId.toString().replace("-", "").substring(0, 8).toUpperCase());
        assertThat(response.receiptUrl()).isEqualTo("https://pg.example/receipt/abc");
        assertThat(response.refundedAmountKrw()).isZero();
        assertThat(response.remainingAmountKrw()).isEqualTo(41_400L);
        assertThat(response.refundStatus()).isEqualTo(BillingRefundStatus.REVIEW_REQUIRED);
        assertThat(response.serviceStartAt()).isEqualTo(subscription.getServiceStartAt());
    }

    @Test
    void returnsTopUpRefundStateAndLeavesServicePeriodNull() {
        UUID userId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID purchaseId = UUID.randomUUID();
        PaymentTransaction payment = PaymentTransaction.builder()
                .paymentTransactionId(paymentId)
                .userId(userId)
                .productCode(BillingProductCode.SERVICE_PASS_7000)
                .status(PaymentTransactionStatus.PAID)
                .amountKrw(9_900L)
                .idempotencyKey("service-pass")
                .topUpPurchaseId(purchaseId)
                .paymentOrigin(PaymentOrigin.PG)
                .currency("KRW")
                .statusChangedAt(LocalDateTime.of(2026, 9, 11, 12, 30))
                .build();
        TopUpPurchase purchase = TopUpPurchase.builder()
                .purchaseId(purchaseId)
                .userId(userId)
                .status(TopUpPurchaseStatus.REFUNDED)
                .policyVersion("v1")
                .priceKrw(9_900L)
                .creditAmount(7_000L)
                .idempotencyKey("purchase")
                .refundedAt(LocalDateTime.of(2026, 9, 11, 12, 45))
                .build();
        given(transactions.findByPaymentTransactionIdAndUserId(paymentId, userId))
                .willReturn(Optional.of(payment));
        given(topUpPurchases.findByPurchaseIdAndUserId(purchaseId, userId)).willReturn(Optional.of(purchase));

        BillingTransactionDetailResponse response = service.getTransaction(userId, paymentId);

        assertThat(response.productCode()).isEqualTo(BillingProductCode.SERVICE_PASS_7000);
        assertThat(response.serviceStartAt()).isNull();
        assertThat(response.serviceEndAt()).isNull();
        assertThat(response.refundedAmountKrw()).isEqualTo(9_900L);
        assertThat(response.remainingAmountKrw()).isZero();
        assertThat(response.refundStatus()).isEqualTo(BillingRefundStatus.COMPLETED);
        assertThat(response.status()).isEqualTo(PaymentTransactionStatus.REFUNDED);
        assertThat(response.statusChangedAt()).isEqualTo(LocalDateTime.of(2026, 9, 11, 12, 45));
    }

    @Test
    void mapsTopUpPendingAndReviewRefundStatesWithoutRefundAmount() {
        UUID userId = UUID.randomUUID();
        UUID purchaseId = UUID.randomUUID();
        for (TopUpPurchaseStatus status : List.of(TopUpPurchaseStatus.REFUND_PENDING,
                TopUpPurchaseStatus.REVIEW_REQUIRED)) {
            UUID paymentId = UUID.randomUUID();
            PaymentTransaction payment = PaymentTransaction.builder()
                    .paymentTransactionId(paymentId).userId(userId)
                    .productCode(BillingProductCode.TOP_UP_7000)
                    .status(PaymentTransactionStatus.PAID).amountKrw(9_900L)
                    .idempotencyKey("payment-" + status).topUpPurchaseId(purchaseId)
                    .paymentOrigin(PaymentOrigin.PG).currency("KRW")
                    .statusChangedAt(LocalDateTime.of(2026, 9, 11, 12, 30)).build();
            TopUpPurchase purchase = TopUpPurchase.builder()
                    .purchaseId(purchaseId).userId(userId).status(status)
                    .policyVersion("v1").priceKrw(9_900L).creditAmount(7_000L)
                    .idempotencyKey("purchase-" + status)
                    .refundRequestedAt(status == TopUpPurchaseStatus.REFUND_PENDING
                            ? LocalDateTime.of(2026, 9, 11, 12, 40) : null)
                    .build();
            given(transactions.findByPaymentTransactionIdAndUserId(paymentId, userId))
                    .willReturn(Optional.of(payment));
            given(topUpPurchases.findByPurchaseIdAndUserId(purchaseId, userId)).willReturn(Optional.of(purchase));

            BillingTransactionDetailResponse response = service.getTransaction(userId, paymentId);

            assertThat(response.refundedAmountKrw()).isZero();
            assertThat(response.refundStatus()).isEqualTo(status == TopUpPurchaseStatus.REFUND_PENDING
                    ? BillingRefundStatus.PROCESSING : BillingRefundStatus.REVIEW_REQUIRED);
            assertThat(response.status()).isEqualTo(status == TopUpPurchaseStatus.REFUND_PENDING
                    ? PaymentTransactionStatus.REFUND_PENDING : PaymentTransactionStatus.REVIEW_REQUIRED);
            if (status == TopUpPurchaseStatus.REFUND_PENDING) {
                assertThat(response.statusChangedAt()).isEqualTo(LocalDateTime.of(2026, 9, 11, 12, 40));
            }
        }
    }

    @Test
    void preservesPaymentFailureStatusWhenPurchaseHasNotEnteredRefundFlow() {
        UUID userId = UUID.randomUUID();
        UUID purchaseId = UUID.randomUUID();
        for (PaymentTransactionStatus paymentStatus : List.of(
                PaymentTransactionStatus.FAILED, PaymentTransactionStatus.REVIEW_REQUIRED)) {
            UUID paymentId = UUID.randomUUID();
            PaymentTransaction payment = PaymentTransaction.builder()
                    .paymentTransactionId(paymentId).userId(userId)
                    .productCode(BillingProductCode.TOP_UP_7000).status(paymentStatus)
                    .amountKrw(9_900L).idempotencyKey("payment-" + paymentStatus)
                    .topUpPurchaseId(purchaseId).paymentOrigin(PaymentOrigin.PG).currency("KRW")
                    .statusChangedAt(LocalDateTime.of(2026, 9, 11, 12, 30)).build();
            TopUpPurchase purchase = TopUpPurchase.builder()
                    .purchaseId(purchaseId).userId(userId).status(TopUpPurchaseStatus.CREATED)
                    .policyVersion("v1").priceKrw(9_900L).creditAmount(7_000L)
                    .idempotencyKey("purchase-" + paymentStatus).build();
            given(transactions.findByPaymentTransactionIdAndUserId(paymentId, userId))
                    .willReturn(Optional.of(payment));
            given(topUpPurchases.findByPurchaseIdAndUserId(purchaseId, userId)).willReturn(Optional.of(purchase));

            assertThat(service.getTransaction(userId, paymentId).status()).isEqualTo(paymentStatus);
        }
    }

    @Test
    void hidesForeignAndMissingTransactionsBehindTheSameNotFound() {
        UUID userId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        given(transactions.findByPaymentTransactionIdAndUserId(paymentId, userId))
                .willReturn(Optional.empty());

        assertThatThrownBy(() -> service.getTransaction(userId, paymentId))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void filtersNonHttpsReceiptEvenForPgOrigin() {
        UUID userId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        PaymentTransaction payment = paidTransaction(userId, PaymentOrigin.PG, "http://pg.example/receipt");
        given(transactions.findByPaymentTransactionIdAndUserId(paymentId, userId))
                .willReturn(Optional.of(payment));

        BillingTransactionDetailResponse response = service.getTransaction(userId, paymentId);

        assertThat(response.receiptUrl()).isNull();
    }

    @Test
    void canonicalizesUppercaseHttpsReceiptScheme() {
        UUID userId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        PaymentTransaction payment = paidTransaction(userId, PaymentOrigin.PG, "HTTPS://pg.example/receipt");
        given(transactions.findByPaymentTransactionIdAndUserId(paymentId, userId))
                .willReturn(Optional.of(payment));

        BillingTransactionDetailResponse response = service.getTransaction(userId, paymentId);

        assertThat(response.receiptUrl()).isEqualTo("https://pg.example/receipt");
    }

    @Test
    void hidesMissingAndManualTestReceipts() {
        UUID userId = UUID.randomUUID();
        UUID missingReceiptPaymentId = UUID.randomUUID();
        PaymentTransaction missingReceipt = paidTransaction(userId, PaymentOrigin.PG, null);
        given(transactions.findByPaymentTransactionIdAndUserId(missingReceiptPaymentId, userId))
                .willReturn(Optional.of(missingReceipt));

        assertThat(service.getTransaction(userId, missingReceiptPaymentId).receiptUrl()).isNull();

        UUID manualPaymentId = UUID.randomUUID();
        PaymentTransaction manualPayment = paidTransaction(
                userId, PaymentOrigin.MANUAL_TEST, "HTTPS://pg.example/manual-receipt");
        given(transactions.findByPaymentTransactionIdAndUserId(manualPaymentId, userId))
                .willReturn(Optional.of(manualPayment));

        assertThat(service.getTransaction(userId, manualPaymentId).receiptUrl()).isNull();
    }

    private PaymentTransaction paidTransaction(UUID userId, PaymentOrigin origin, String receiptUrl) {
        return PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID())
                .userId(userId)
                .productCode(BillingProductCode.PRO_SIX_MONTH)
                .status(PaymentTransactionStatus.PAID)
                .amountKrw(41_400L)
                .idempotencyKey(UUID.randomUUID().toString())
                .paymentOrigin(origin)
                .currency("KRW")
                .receiptUrl(receiptUrl)
                .statusChangedAt(LocalDateTime.of(2026, 7, 15, 12, 30))
                .build();
    }
}
