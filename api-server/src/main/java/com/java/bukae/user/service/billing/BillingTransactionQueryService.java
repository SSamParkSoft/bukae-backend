package com.java.bukae.user.service.billing;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.billing.BillingRefundStatus;
import com.java.bukae.user.dto.billing.BillingTransactionDetailResponse;
import com.java.bukae.user.dto.billing.BillingTransactionPageResponse;
import com.java.bukae.user.dto.billing.BillingTransactionSummaryResponse;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionRefundProviderStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BillingTransactionQueryService {
    private final PaymentTransactionRepository transactions;
    private final SubscriptionRepository subscriptions;
    private final TopUpPurchaseRepository topUpPurchases;

    public BillingTransactionPageResponse getTransactions(UUID userId, int page, int size) {
        requireUserId(userId);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(50, Math.max(1, size));
        Page<PaymentTransaction> result = transactions
                .findByUserIdOrderByCreatedAtDescPaymentTransactionIdDesc(
                        userId, PageRequest.of(safePage, safeSize));
        Map<UUID, TopUpPurchase> topUpPurchasesById = loadPageTopUps(userId, result.getContent());
        List<BillingTransactionSummaryResponse> items = result.getContent().stream()
                .map(payment -> toSummary(payment, topUpPurchasesById.get(payment.getTopUpPurchaseId())))
                .toList();
        return new BillingTransactionPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.hasPrevious(),
                result.hasNext());
    }

    public BillingTransactionDetailResponse getTransaction(UUID userId, UUID paymentTransactionId) {
        requireUserId(userId);
        if (paymentTransactionId == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        PaymentTransaction payment = transactions
                .findByPaymentTransactionIdAndUserId(paymentTransactionId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        boolean oneTimePayment = payment.getProductCode().isTopUpProduct()
                || payment.getTopUpPurchaseId() != null;
        Subscription subscription = oneTimePayment ? null : Optional.ofNullable(payment.getSubscriptionId())
                .flatMap(subscriptions::findById)
                .filter(candidate -> userId.equals(candidate.getUserId()))
                .orElse(null);
        TopUpPurchase topUpPurchase = oneTimePayment && payment.getTopUpPurchaseId() != null
                ? topUpPurchases.findByPurchaseIdAndUserId(payment.getTopUpPurchaseId(), userId).orElse(null)
                : null;
        RefundProjection refund = refundProjection(subscription, topUpPurchase);
        return new BillingTransactionDetailResponse(
                payment.getPaymentTransactionId(),
                displayReference(payment),
                payment.getProductCode(),
                displayedStatus(payment, topUpPurchase),
                payment.getAmountKrw(),
                payment.getCurrency(),
                payment.getPaidAt(),
                payment.getCreatedAt(),
                displayedStatusChangedAt(payment, topUpPurchase),
                subscription == null ? null : subscription.getServiceStartAt(),
                subscription == null ? null : subscription.getServiceEndAt(),
                refund.refundedAmountKrw(),
                Math.max(0L, payment.getAmountKrw() - refund.refundedAmountKrw()),
                refund.status(),
                payment.getPaymentOrigin() == PaymentOrigin.MANUAL_TEST,
                safeReceiptUrl(payment));
    }

    private BillingTransactionSummaryResponse toSummary(PaymentTransaction payment, TopUpPurchase topUpPurchase) {
        return new BillingTransactionSummaryResponse(
                payment.getPaymentTransactionId(),
                payment.getProductCode(),
                displayedStatus(payment, topUpPurchase),
                payment.getAmountKrw(),
                payment.getCurrency(),
                payment.getPaidAt(),
                payment.getCreatedAt(),
                payment.getPaymentOrigin() == PaymentOrigin.MANUAL_TEST);
    }

    private Map<UUID, TopUpPurchase> loadPageTopUps(UUID userId, List<PaymentTransaction> payments) {
        List<UUID> purchaseIds = payments.stream()
                .filter(payment -> payment.getProductCode().isTopUpProduct()
                        || payment.getTopUpPurchaseId() != null)
                .map(PaymentTransaction::getTopUpPurchaseId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (purchaseIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, TopUpPurchase> purchasesById = new HashMap<>();
        topUpPurchases.findAllByPurchaseIdInAndUserId(purchaseIds, userId).stream()
                .forEach(purchase -> purchasesById.put(purchase.getPurchaseId(), purchase));
        return purchasesById;
    }

    private PaymentTransactionStatus displayedStatus(PaymentTransaction payment, TopUpPurchase topUpPurchase) {
        if (topUpPurchase == null) {
            return payment.getStatus();
        }
        return switch (topUpPurchase.getStatus()) {
            case CREATED, PAID, FAILED -> payment.getStatus();
            case REFUND_PENDING -> PaymentTransactionStatus.REFUND_PENDING;
            case REFUNDED -> PaymentTransactionStatus.REFUNDED;
            case REVIEW_REQUIRED -> PaymentTransactionStatus.REVIEW_REQUIRED;
        };
    }

    private java.time.LocalDateTime displayedStatusChangedAt(
            PaymentTransaction payment, TopUpPurchase topUpPurchase) {
        if (topUpPurchase == null) {
            return payment.getStatusChangedAt();
        }
        return switch (topUpPurchase.getStatus()) {
            case REFUND_PENDING -> Optional.ofNullable(topUpPurchase.getRefundRequestedAt())
                    .orElse(payment.getStatusChangedAt());
            case REFUNDED -> Optional.ofNullable(topUpPurchase.getRefundedAt())
                    .orElse(payment.getStatusChangedAt());
            case REVIEW_REQUIRED -> Optional.ofNullable(topUpPurchase.getUpdatedAt())
                    .orElse(payment.getStatusChangedAt());
            case CREATED, PAID, FAILED -> payment.getStatusChangedAt();
        };
    }

    private RefundProjection refundProjection(Subscription subscription, TopUpPurchase topUpPurchase) {
        if (topUpPurchase != null) {
            return switch (topUpPurchase.getStatus()) {
                case REFUNDED -> new RefundProjection(
                        Optional.ofNullable(topUpPurchase.getPriceKrw()).orElse(0L),
                        BillingRefundStatus.COMPLETED);
                case REFUND_PENDING -> new RefundProjection(0L, BillingRefundStatus.PROCESSING);
                case REVIEW_REQUIRED -> new RefundProjection(0L, BillingRefundStatus.REVIEW_REQUIRED);
                case CREATED, PAID, FAILED -> new RefundProjection(0L, BillingRefundStatus.NONE);
            };
        }
        if (subscription == null || subscription.getRefundAttemptId() == null) {
            return new RefundProjection(0L, BillingRefundStatus.NONE);
        }
        if (subscription.getStatus() == SubscriptionStatus.REVIEW_REQUIRED) {
            return new RefundProjection(0L, BillingRefundStatus.REVIEW_REQUIRED);
        }
        if (subscription.getRefundProviderStatus() == SubscriptionRefundProviderStatus.SUCCEEDED) {
            return new RefundProjection(
                    Optional.ofNullable(subscription.getRefundAmountKrw()).orElse(0L),
                    BillingRefundStatus.COMPLETED);
        }
        return new RefundProjection(0L, BillingRefundStatus.PROCESSING);
    }

    private String displayReference(PaymentTransaction payment) {
        String compact = payment.getPaymentTransactionId().toString().replace("-", "");
        return "BKA-" + compact.substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private String safeReceiptUrl(PaymentTransaction payment) {
        if (payment.getPaymentOrigin() != PaymentOrigin.PG || payment.getReceiptUrl() == null) {
            return null;
        }
        try {
            URI receipt = URI.create(payment.getReceiptUrl());
            if (!"https".equalsIgnoreCase(receipt.getScheme()) || receipt.getHost() == null) {
                return null;
            }
            String value = receipt.toString();
            return "https" + value.substring(receipt.getScheme().length());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private void requireUserId(UUID userId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }

    private record RefundProjection(long refundedAmountKrw, BillingRefundStatus status) {
    }
}
