package com.java.bukae.user.service.billing;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.billing.*;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionRefundProviderStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BillingTransactionQueryService {
    private final PaymentTransactionRepository transactions;
    private final SubscriptionRepository subscriptions;

    public BillingTransactionPageResponse getTransactions(UUID userId, int page, int size) {
        requireUserId(userId);
        Page<PaymentTransaction> result = transactions.findByUserIdOrderByCreatedAtDescPaymentTransactionIdDesc(
                userId, PageRequest.of(Math.max(0, page), Math.min(50, Math.max(1, size))));
        List<BillingTransactionSummaryResponse> items = result.getContent().stream()
                .map(this::toSummary)
                .toList();
        return new BillingTransactionPageResponse(items, result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages(), result.hasPrevious(), result.hasNext());
    }

    public BillingTransactionDetailResponse getTransaction(UUID userId, UUID paymentTransactionId) {
        requireUserId(userId);
        if (paymentTransactionId == null) throw new BusinessException(ErrorCode.NOT_FOUND);
        PaymentTransaction payment = transactions.findByPaymentTransactionIdAndUserId(paymentTransactionId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        Subscription subscription = Optional.ofNullable(payment.getSubscriptionId())
                .flatMap(subscriptions::findById)
                .filter(candidate -> userId.equals(candidate.getUserId()))
                .orElse(null);
        RefundProjection refund = refundProjection(subscription);
        return new BillingTransactionDetailResponse(
                payment.getPaymentTransactionId(), displayReference(payment), payment.getProductCode(),
                displayedStatus(payment, subscription), payment.getAmountKrw(), payment.getCurrency(),
                payment.getPaidAt(), payment.getCreatedAt(), displayedStatusChangedAt(payment, subscription),
                subscription == null ? null : subscription.getServiceStartAt(),
                subscription == null ? null : subscription.getServiceEndAt(),
                refund.refundedAmountKrw(), Math.max(0L, payment.getAmountKrw() - refund.refundedAmountKrw()),
                refund.status(), payment.getPaymentOrigin() == PaymentOrigin.MANUAL_TEST, safeReceiptUrl(payment));
    }

    private BillingTransactionSummaryResponse toSummary(PaymentTransaction payment) {
        return new BillingTransactionSummaryResponse(
                payment.getPaymentTransactionId(), payment.getProductCode(), payment.getStatus(),
                payment.getAmountKrw(), payment.getCurrency(), payment.getPaidAt(), payment.getCreatedAt(),
                payment.getPaymentOrigin() == PaymentOrigin.MANUAL_TEST);
    }

    private static PaymentTransactionStatus displayedStatus(
            PaymentTransaction payment, Subscription subscription) {
        if (subscription == null || subscription.getRefundAttemptId() == null) return payment.getStatus();
        if (subscription.getStatus() == SubscriptionStatus.REVIEW_REQUIRED) {
            return PaymentTransactionStatus.REVIEW_REQUIRED;
        }
        if (subscription.getStatus() == SubscriptionStatus.REFUND_PENDING) {
            return PaymentTransactionStatus.REFUND_PENDING;
        }
        return payment.getStatus();
    }

    private static java.time.LocalDateTime displayedStatusChangedAt(
            PaymentTransaction payment, Subscription subscription) {
        if (subscription != null && (subscription.getStatus() == SubscriptionStatus.REFUND_PENDING
                || subscription.getStatus() == SubscriptionStatus.REVIEW_REQUIRED)) {
            return Optional.ofNullable(subscription.getRefundRequestedAt()).orElse(payment.getStatusChangedAt());
        }
        return payment.getStatusChangedAt();
    }

    private static RefundProjection refundProjection(Subscription subscription) {
        if (subscription == null || subscription.getRefundAttemptId() == null) {
            return new RefundProjection(0L, BillingRefundStatus.NONE);
        }
        if (subscription.getStatus() == SubscriptionStatus.REFUNDED
                && subscription.getRefundProviderStatus() == SubscriptionRefundProviderStatus.SUCCEEDED) {
            return new RefundProjection(Optional.ofNullable(subscription.getRefundAmountKrw()).orElse(0L),
                    BillingRefundStatus.COMPLETED);
        }
        if (subscription.getStatus() == SubscriptionStatus.REVIEW_REQUIRED) {
            return new RefundProjection(0L, BillingRefundStatus.REVIEW_REQUIRED);
        }
        return new RefundProjection(0L, BillingRefundStatus.PROCESSING);
    }

    private static String displayReference(PaymentTransaction payment) {
        String compact = payment.getPaymentTransactionId().toString().replace("-", "");
        return "BKA-" + compact.substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private static String safeReceiptUrl(PaymentTransaction payment) {
        if (payment.getPaymentOrigin() != PaymentOrigin.PG || payment.getReceiptUrl() == null) return null;
        try {
            URI receipt = URI.create(payment.getReceiptUrl());
            if (!"https".equalsIgnoreCase(receipt.getScheme()) || receipt.getHost() == null) return null;
            String value = receipt.toString();
            return "https" + value.substring(receipt.getScheme().length());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static void requireUserId(UUID userId) {
        if (userId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
    }

    private record RefundProjection(long refundedAmountKrw, BillingRefundStatus status) {
    }
}
