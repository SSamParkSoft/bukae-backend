package com.java.bukae.user.service.purchase;

import com.java.bukae.user.dto.billing.TopUpRefundQuoteResponse;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.service.payment.TopUpRefundPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TopUpRefundQuoteService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final PaymentTransactionRepository transactions;
    private final TopUpPurchaseRepository purchases;
    private final CreditBucketRepository buckets;
    private final TopUpRefundPort refundPort;
    private final Clock clock;

    public TopUpRefundQuoteResponse quote(UUID userId, UUID paymentTransactionId) {
        if (userId == null || paymentTransactionId == null) {
            throw new com.java.bukae.exception.BusinessException(
                    com.java.bukae.exception.ErrorCode.INVALID_INPUT_VALUE);
        }
        PaymentTransaction payment = transactions.findByPaymentTransactionIdAndUserId(paymentTransactionId, userId)
                .orElseThrow(() -> new com.java.bukae.exception.BusinessException(
                        com.java.bukae.exception.ErrorCode.NOT_FOUND));
        if (payment.getProductCode() == null
                || !payment.getProductCode().isTopUpProduct() || payment.getTopUpPurchaseId() == null) {
            return ineligible("PAYMENT_NOT_REFUNDABLE");
        }
        if (payment.getPaymentOrigin() != PaymentOrigin.PG) return ineligible("PAYMENT_NOT_REFUNDABLE");
        TopUpPurchase purchase = purchases.findByPurchaseIdAndUserId(payment.getTopUpPurchaseId(), userId)
                .orElseThrow(() -> new com.java.bukae.exception.BusinessException(
                        com.java.bukae.exception.ErrorCode.NOT_FOUND));
        if (purchase.getStatus() == TopUpPurchaseStatus.REFUNDED
                || payment.getStatus() == PaymentTransactionStatus.REFUNDED) {
            return ineligible("REFUND_ALREADY_COMPLETED");
        }
        if (purchase.getStatus() == TopUpPurchaseStatus.REFUND_PENDING) {
            return ineligible("REFUND_IN_PROGRESS");
        }
        if (purchase.getStatus() == TopUpPurchaseStatus.REVIEW_REQUIRED) {
            return ineligible("REFUND_REVIEW_REQUIRED");
        }
        if (payment.getStatus() != PaymentTransactionStatus.PAID
                || purchase.getStatus() != TopUpPurchaseStatus.PAID
                || purchase.getPaymentReference() == null
                || !purchase.getPaymentReference().equals(payment.getPaymentReference())) {
            return ineligible("PAYMENT_NOT_REFUNDABLE");
        }
        if (!Objects.equals(payment.getAmountKrw(), purchase.getPriceKrw())
                || !"KRW".equals(payment.getCurrency())
                || payment.getPaymentReference() == null
                || !payment.getPaymentReference().equals(purchase.getPaymentReference())) {
            return ineligible("PAYMENT_NOT_REFUNDABLE");
        }
        var bucket = buckets.findByGrantKey("topup:v1:" + purchase.getPurchaseId()).orElse(null);
        LocalDateTime now = LocalDateTime.now(clock.withZone(SEOUL));
        if (bucket == null || !userId.equals(bucket.getUserId())
                || bucket.getBucketType() != com.java.bukae.user.entity.credit.CreditBucketType.TOP_UP
                || !purchase.getCreditAmount().equals(bucket.getGrantedAmount())) {
            return ineligible("PAYMENT_NOT_REFUNDABLE");
        }
        if (bucket.getExpiresAt() == null || !bucket.getExpiresAt().isAfter(now)) {
            return ineligible("CREDIT_EXPIRED");
        }
        if (bucket.getReservedAmount() != 0L || bucket.getRefundHeldAmount() != 0L
                || !bucket.getAvailableAmount().equals(bucket.getGrantedAmount())) {
            return ineligible(bucket.getReservedAmount() != 0L || bucket.getRefundHeldAmount() != 0L
                    ? "CREDIT_RESERVATION_IN_PROGRESS" : "CREDIT_ALREADY_USED");
        }
        if (!refundPort.enabled()) return ineligible("REFUND_PROVIDER_UNAVAILABLE");
        return new TopUpRefundQuoteResponse(true, purchase.getPriceKrw(), null);
    }

    /**
     * Validates the immutable payment -> purchase -> grant bucket link for an
     * already-requested refund.  Recovery must perform this check even though
     * the normal quote is unavailable once the purchase is pending/review.
     */
    public boolean validRefundProvenance(UUID userId, PaymentTransaction payment, TopUpPurchase purchase) {
        if (userId == null || payment == null || purchase == null
                || !userId.equals(payment.getUserId())
                || !userId.equals(purchase.getUserId())
                || payment.getProductCode() == null || !payment.getProductCode().isTopUpProduct()
                || payment.getPaymentOrigin() != PaymentOrigin.PG
                || payment.getTopUpPurchaseId() == null
                || !payment.getTopUpPurchaseId().equals(purchase.getPurchaseId())
                || !Objects.equals(payment.getAmountKrw(), purchase.getPriceKrw())
                || !"KRW".equals(payment.getCurrency())
                || payment.getPaymentReference() == null
                || !payment.getPaymentReference().equals(purchase.getPaymentReference())
                || purchase.getCreditAmount() == null || purchase.getCreditAmount() <= 0) {
            return false;
        }
        var bucket = buckets.findByGrantKey("topup:v1:" + purchase.getPurchaseId()).orElse(null);
        return bucket != null
                && userId.equals(bucket.getUserId())
                && bucket.getBucketType() == com.java.bukae.user.entity.credit.CreditBucketType.TOP_UP
                && Objects.equals(purchase.getCreditAmount(), bucket.getGrantedAmount());
    }

    private static TopUpRefundQuoteResponse ineligible(String reason) {
        return new TopUpRefundQuoteResponse(false, 0L, reason);
    }
}
