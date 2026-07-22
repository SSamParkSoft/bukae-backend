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
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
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

@ExtendWith(MockitoExtension.class)
class BillingTransactionQueryServiceTest {
    @Mock
    private PaymentTransactionRepository transactions;
    @Mock
    private SubscriptionRepository subscriptions;
    @InjectMocks
    private BillingTransactionQueryService service;

    @Test
    void returnsNewestTransactionsForAuthenticatedOwner() {
        UUID userId = UUID.randomUUID();
        PaymentTransaction payment = paidTransaction(userId, PaymentOrigin.MANUAL_TEST, null);
        given(transactions.findByUserIdAndSubscriptionIdIsNotNullOrderByCreatedAtDescPaymentTransactionIdDesc(
                eq(userId), any(PageRequest.class)))
                .willReturn(new PageImpl<>(List.of(payment), PageRequest.of(0, 20), 1));

        BillingTransactionPageResponse response = service.getTransactions(userId, 0, 20);

        assertThat(response.items()).singleElement().satisfies(item -> {
            assertThat(item.currency()).isEqualTo("KRW");
            assertThat(item.testPayment()).isTrue();
            assertThat(item.productCode()).isEqualTo(BillingProductCode.PRO_SIX_MONTH);
        });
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
        assertThat(response.refundedAmountKrw()).isEqualTo(6_900L);
        assertThat(response.remainingAmountKrw()).isEqualTo(34_500L);
        assertThat(response.refundStatus()).isEqualTo(BillingRefundStatus.COMPLETED);
        assertThat(response.serviceStartAt()).isEqualTo(subscription.getServiceStartAt());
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
