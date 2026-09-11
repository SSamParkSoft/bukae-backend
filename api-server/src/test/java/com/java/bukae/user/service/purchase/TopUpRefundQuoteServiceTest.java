package com.java.bukae.user.service.purchase;

import com.java.bukae.user.dto.billing.TopUpRefundQuoteResponse;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditBucketType;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.service.payment.TopUpRefundPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class TopUpRefundQuoteServiceTest {
    private static final UUID USER = UUID.randomUUID();
    private static final UUID PAYMENT_ID = UUID.randomUUID();
    private static final UUID PURCHASE_ID = UUID.randomUUID();
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 9, 11, 12, 0);

    @Mock PaymentTransactionRepository transactions;
    @Mock TopUpPurchaseRepository purchases;
    @Mock CreditBucketRepository buckets;
    @Mock TopUpRefundPort refundPort;
    private TopUpRefundQuoteService service;
    private PaymentTransaction payment;
    private TopUpPurchase purchase;
    private CreditBucket bucket;

    @BeforeEach
    void setUp() {
        service = new TopUpRefundQuoteService(transactions, purchases, buckets, refundPort,
                Clock.fixed(Instant.parse("2026-09-11T03:00:00Z"), ZoneOffset.UTC));
        payment = PaymentTransaction.builder().paymentTransactionId(PAYMENT_ID).userId(USER)
                .productCode(BillingProductCode.TOP_UP_7000).status(PaymentTransactionStatus.PAID)
                .paymentOrigin(PaymentOrigin.PG).amountKrw(10_000L).currency("KRW")
                .paymentReference("pay-key").topUpPurchaseId(PURCHASE_ID)
                .idempotencyKey("order").statusChangedAt(NOW).build();
        purchase = TopUpPurchase.builder().purchaseId(PURCHASE_ID).userId(USER)
                .status(TopUpPurchaseStatus.PAID).policyVersion("v1").priceKrw(10_000L)
                .creditAmount(7_000L).paymentReference("pay-key").idempotencyKey("purchase").build();
        bucket = CreditBucket.builder().bucketId(UUID.randomUUID()).userId(USER).bucketType(CreditBucketType.TOP_UP)
                .grantKey("topup:v1:" + PURCHASE_ID).grantedAmount(7_000L).availableAmount(7_000L)
                .reservedAmount(0L).refundHeldAmount(0L).grantedAt(NOW.minusDays(1))
                .expiresAt(NOW.plusMonths(1)).build();
        when(transactions.findByPaymentTransactionIdAndUserId(PAYMENT_ID, USER)).thenReturn(Optional.of(payment));
        when(purchases.findByPurchaseIdAndUserId(PURCHASE_ID, USER)).thenReturn(Optional.of(purchase));
        lenient().when(buckets.findByGrantKey(anyString())).thenReturn(Optional.of(bucket));
        lenient().when(refundPort.enabled()).thenReturn(true);
    }

    @Test
    void unusedPurchase_isFullyRefundableWithinExpiry() {
        TopUpRefundQuoteResponse quote = service.quote(USER, PAYMENT_ID);

        assertThat(quote).isEqualTo(new TopUpRefundQuoteResponse(true, 10_000L, null));
    }

    @Test
    void expiredCredit_isRejectedEvenWhenCompletelyUnused() {
        bucket = CreditBucket.builder().bucketId(bucket.getBucketId()).userId(USER).bucketType(CreditBucketType.TOP_UP)
                .grantKey(bucket.getGrantKey()).grantedAmount(7_000L).availableAmount(7_000L)
                .reservedAmount(0L).refundHeldAmount(0L).grantedAt(NOW.minusMonths(2))
                .expiresAt(NOW).build();
        when(buckets.findByGrantKey(anyString())).thenReturn(Optional.of(bucket));

        assertThat(service.quote(USER, PAYMENT_ID)).isEqualTo(
                new TopUpRefundQuoteResponse(false, 0L, "CREDIT_EXPIRED"));
    }

    @Test
    void usedOrReservedCredit_isNotRefundable() {
        bucket.reserve(1_000L);

        assertThat(service.quote(USER, PAYMENT_ID)).isEqualTo(
                new TopUpRefundQuoteResponse(false, 0L, "CREDIT_RESERVATION_IN_PROGRESS"));
    }

    @Test
    void mismatchedPaidAmount_isNotRefundable() {
        PaymentTransaction mismatched = PaymentTransaction.builder().paymentTransactionId(PAYMENT_ID).userId(USER)
                .productCode(BillingProductCode.TOP_UP_7000).status(PaymentTransactionStatus.PAID)
                .paymentOrigin(PaymentOrigin.PG).amountKrw(9_900L).currency("KRW")
                .paymentReference("pay-key").topUpPurchaseId(PURCHASE_ID)
                .idempotencyKey("order").statusChangedAt(NOW).build();
        when(transactions.findByPaymentTransactionIdAndUserId(PAYMENT_ID, USER)).thenReturn(Optional.of(mismatched));

        assertThat(service.quote(USER, PAYMENT_ID)).isEqualTo(
                new TopUpRefundQuoteResponse(false, 0L, "PAYMENT_NOT_REFUNDABLE"));
    }

    @Test
    void mismatchedCurrency_isNotRefundable() {
        payment = PaymentTransaction.builder().paymentTransactionId(PAYMENT_ID).userId(USER)
                .productCode(BillingProductCode.TOP_UP_7000).status(PaymentTransactionStatus.PAID)
                .paymentOrigin(PaymentOrigin.PG).amountKrw(10_000L).currency("USD")
                .paymentReference("pay-key").topUpPurchaseId(PURCHASE_ID)
                .idempotencyKey("order").statusChangedAt(NOW).build();
        when(transactions.findByPaymentTransactionIdAndUserId(PAYMENT_ID, USER)).thenReturn(Optional.of(payment));

        assertThat(service.quote(USER, PAYMENT_ID)).isEqualTo(
                new TopUpRefundQuoteResponse(false, 0L, "PAYMENT_NOT_REFUNDABLE"));
    }

    @Test
    void mismatchedPaymentReference_isNotRefundable() {
        payment = PaymentTransaction.builder().paymentTransactionId(PAYMENT_ID).userId(USER)
                .productCode(BillingProductCode.TOP_UP_7000).status(PaymentTransactionStatus.PAID)
                .paymentOrigin(PaymentOrigin.PG).amountKrw(10_000L).currency("KRW")
                .paymentReference("different-key").topUpPurchaseId(PURCHASE_ID)
                .idempotencyKey("order").statusChangedAt(NOW).build();
        when(transactions.findByPaymentTransactionIdAndUserId(PAYMENT_ID, USER)).thenReturn(Optional.of(payment));

        assertThat(service.quote(USER, PAYMENT_ID)).isEqualTo(
                new TopUpRefundQuoteResponse(false, 0L, "PAYMENT_NOT_REFUNDABLE"));
    }

    @Test
    void foreignBucket_isNotRefundable() {
        CreditBucket foreign = CreditBucket.builder().bucketId(bucket.getBucketId()).userId(UUID.randomUUID())
                .bucketType(CreditBucketType.TOP_UP).grantKey(bucket.getGrantKey()).grantedAmount(7_000L)
                .availableAmount(7_000L).reservedAmount(0L).refundHeldAmount(0L).grantedAt(NOW.minusDays(1))
                .expiresAt(NOW.plusMonths(1)).build();
        when(buckets.findByGrantKey(anyString())).thenReturn(Optional.of(foreign));

        assertThat(service.quote(USER, PAYMENT_ID)).isEqualTo(
                new TopUpRefundQuoteResponse(false, 0L, "PAYMENT_NOT_REFUNDABLE"));
    }

    @Test
    void nonTopUpGrantBucket_isNotRefundable() {
        CreditBucket planBucket = CreditBucket.builder().bucketId(bucket.getBucketId()).userId(USER)
                .bucketType(CreditBucketType.PRO_PLAN).grantKey(bucket.getGrantKey()).grantedAmount(7_000L)
                .availableAmount(7_000L).reservedAmount(0L).refundHeldAmount(0L).grantedAt(NOW.minusDays(1))
                .expiresAt(NOW.plusMonths(1)).build();
        when(buckets.findByGrantKey(anyString())).thenReturn(Optional.of(planBucket));

        assertThat(service.quote(USER, PAYMENT_ID)).isEqualTo(
                new TopUpRefundQuoteResponse(false, 0L, "PAYMENT_NOT_REFUNDABLE"));
    }
}
