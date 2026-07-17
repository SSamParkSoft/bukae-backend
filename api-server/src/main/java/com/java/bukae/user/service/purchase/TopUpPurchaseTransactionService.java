package com.java.bukae.user.service.purchase;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.payment.PaymentSnapshot;
import com.java.bukae.user.service.payment.PaymentStatus;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class TopUpPurchaseTransactionService {
    private final TopUpPurchaseRepository purchaseRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final TopUpEligibilityService eligibilityService;
    private final CreditEventRepository eventRepository;
    private final CreditLedgerService creditLedgerService;
    private final AccountLifecycleFence lifecycleFence;

    @Transactional
    public Optional<CreditEvent> settle(
            UUID purchaseId, String paymentReference, PaymentSnapshot payment, LocalDateTime now) {
        UUID subscriptionId = purchaseRepository.findQualifyingSubscriptionIdByPurchaseId(purchaseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        Subscription subscription = subscriptionRepository.findByIdForUpdate(subscriptionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        TopUpPurchase purchase = purchaseRepository.findByIdForUpdate(purchaseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        validatePayment(purchase, paymentReference, payment, PaymentStatus.PAID);
        if (purchase.getStatus() == TopUpPurchaseStatus.PAID) {
            return eventRepository.findByIdempotencyKey("topup:v1:" + purchaseId);
        }
        if (purchase.getStatus() == TopUpPurchaseStatus.REVIEW_REQUIRED) {
            log.warn("[TopUpPurchase] duplicate provider PAID requires reconciliation - purchaseId={}, reviewReason={}",
                    purchaseId, purchase.getReviewReason());
            return Optional.empty();
        }
        if (purchase.getStatus() != TopUpPurchaseStatus.CREATED) {
            TopUpPurchaseStatus previousStatus = purchase.getStatus();
            purchase.markProviderPaidConflict(now, "PROVIDER_PAID_FROM_" + previousStatus.name());
            log.warn("[TopUpPurchase] provider PAID conflicts with local state - purchaseId={}, localStatus={}",
                    purchaseId, previousStatus);
            return Optional.empty();
        }
        if (!purchase.getQualifyingSubscriptionId().equals(subscription.getSubscriptionId())
                || !eligibilityService.isEligible(subscription, purchase.getUserId(), now)) {
            purchase.markPaidReviewRequired(now, "PAID_CALLBACK_AFTER_ENTITLEMENT_END");
            return Optional.empty();
        }
        CreditEvent event = creditLedgerService.grantTopUp(
                purchase.getUserId(), purchaseId, purchase.getCreditAmount(), now);
        purchase.markPaid(now);
        return Optional.of(event);
    }

    @Transactional
    public TopUpRefundPreparation prepareRefund(UUID purchaseId, String paymentReference, LocalDateTime now) {
        UUID userId = purchaseRepository.findById(purchaseId)
                .map(TopUpPurchase::getUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        lifecycleFence.lockActive(userId);
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        if (purchase.getStatus() == TopUpPurchaseStatus.REFUND_PENDING
                || purchase.getStatus() == TopUpPurchaseStatus.REVIEW_REQUIRED) {
            if (purchase.getRefundAttemptId() == null) {
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
            }
            return new TopUpRefundPreparation(refundEvent(purchase), purchase.getRefundAttemptId(), purchase.getPriceKrw());
        }
        if (purchase.getStatus() != TopUpPurchaseStatus.PAID) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        purchase.markRefundPending(now);
        CreditEvent event = creditLedgerService.prepareTopUpRefund(
                        purchase.getUserId(), purchaseId, purchase.getRefundAttemptId(), now)
                .orElseThrow(() -> new BusinessException(ErrorCode.TOP_UP_REFUND_NOT_ALLOWED));
        return new TopUpRefundPreparation(event, purchase.getRefundAttemptId(), purchase.getPriceKrw());
    }

    @Transactional
    public CreditEvent completeRefund(UUID purchaseId, String paymentReference, LocalDateTime now) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        if (purchase.getStatus() == TopUpPurchaseStatus.REFUNDED) return refundEvent(purchase);
        if (purchase.getStatus() != TopUpPurchaseStatus.REFUND_PENDING
                && purchase.getStatus() != TopUpPurchaseStatus.REVIEW_REQUIRED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        CreditEvent event = creditLedgerService.completeTopUpRefund(
                purchase.getUserId(), purchaseId, purchase.getRefundAttemptId(), now);
        purchase.markRefunded(now);
        return event;
    }

    @Transactional
    public CreditEvent compensateRefund(UUID purchaseId, String paymentReference, LocalDateTime now) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        if (purchase.getStatus() != TopUpPurchaseStatus.REFUND_PENDING
                && purchase.getStatus() != TopUpPurchaseStatus.REVIEW_REQUIRED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        CreditEvent event = creditLedgerService.compensateTopUpRefund(
                purchase.getUserId(), purchaseId, purchase.getRefundAttemptId(), now);
        purchase.restorePaidAfterRefundFailure();
        return event;
    }

    @Transactional
    public TopUpPurchase markRefundReviewRequired(UUID purchaseId, String paymentReference, String reason) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        if (purchase.getStatus() != TopUpPurchaseStatus.REFUNDED) purchase.markReviewRequired(reason);
        return purchase;
    }

    @Transactional
    public TopUpPurchase handleProviderRefunded(
            UUID purchaseId, String paymentReference, PaymentSnapshot payment, LocalDateTime now) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        validatePayment(purchase, paymentReference, payment, PaymentStatus.REFUNDED);
        if (purchase.getStatus() == TopUpPurchaseStatus.REFUNDED) return purchase;
        if (purchase.getStatus() == TopUpPurchaseStatus.REVIEW_REQUIRED) {
            Optional<CreditEvent> heldRefund = purchase.getRefundAttemptId() == null
                    ? Optional.empty()
                    : eventRepository.findByIdempotencyKey(
                            "topup-refund:v1:" + purchaseId + ":" + purchase.getRefundAttemptId());
            if (heldRefund.isPresent() && !heldRefund.get().isSettled()) {
                creditLedgerService.completeTopUpRefund(
                        purchase.getUserId(), purchaseId, purchase.getRefundAttemptId(), now);
                purchase.markRefunded(now);
            } else if (eventRepository.findByIdempotencyKey("topup:v1:" + purchaseId).isEmpty()) {
                purchase.markRefunded(now);
            }
            return purchase;
        }
        if (purchase.getStatus() == TopUpPurchaseStatus.CREATED) {
            purchase.markRefunded(now);
            return purchase;
        }
        if (purchase.getStatus() == TopUpPurchaseStatus.REFUND_PENDING) {
            creditLedgerService.completeTopUpRefund(
                    purchase.getUserId(), purchaseId, purchase.getRefundAttemptId(), now);
            purchase.markRefunded(now);
            return purchase;
        }
        if (purchase.getStatus() == TopUpPurchaseStatus.PAID) {
            purchase.markRefundPending(now);
            Optional<CreditEvent> prepared = creditLedgerService.prepareTopUpRefund(
                    purchase.getUserId(), purchaseId, purchase.getRefundAttemptId(), now);
            if (prepared.isEmpty()) {
                purchase.markReviewRequired("PROVIDER_REFUNDED_WITH_USED_OR_RESERVED_CREDIT");
                return purchase;
            }
            creditLedgerService.completeTopUpRefund(
                    purchase.getUserId(), purchaseId, purchase.getRefundAttemptId(), now);
            purchase.markRefunded(now);
            return purchase;
        }
        purchase.markReviewRequired("PROVIDER_REFUNDED_FROM_UNEXPECTED_STATE");
        return purchase;
    }

    @Transactional
    public TopUpPurchase fail(UUID purchaseId, String paymentReference, PaymentSnapshot payment) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        validatePayment(purchase, paymentReference, payment, PaymentStatus.FAILED);
        if (purchase.getStatus() == TopUpPurchaseStatus.FAILED) return purchase;
        if (purchase.getStatus() != TopUpPurchaseStatus.CREATED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        purchase.markFailed();
        return purchase;
    }

    private TopUpPurchase lockPurchase(UUID purchaseId, String paymentReference) {
        TopUpPurchase purchase = purchaseRepository.findByIdForUpdate(purchaseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (paymentReference == null || !paymentReference.equals(purchase.getPaymentReference())) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        return purchase;
    }

    private CreditEvent refundEvent(TopUpPurchase purchase) {
        return eventRepository.findByIdempotencyKey(
                "topup-refund:v1:" + purchase.getPurchaseId() + ":" + purchase.getRefundAttemptId())
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT));
    }

    private void validatePayment(TopUpPurchase purchase, String reference, PaymentSnapshot payment,
                                 PaymentStatus expectedStatus) {
        if (reference == null || !reference.equals(purchase.getPaymentReference())
                || payment == null || payment.status() != expectedStatus
                || payment.amount() != purchase.getPriceKrw() || !"KRW".equals(payment.currency())) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
    }
}
