package com.java.bukae.user.service.purchase;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.entity.purchase.TopUpRefundProviderStatus;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.payment.PaymentSnapshot;
import com.java.bukae.user.service.payment.PaymentStatus;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.config.ApplicationClockConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.Clock;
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
    private final BillingCheckoutSessionRepository checkoutSessionRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final Clock applicationClock;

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
    public OneTimeClaim claimBillingPayment(
            UUID userId, UUID checkoutSessionId, String orderId, long amount, LocalDateTime now) {
        requireIds(userId, checkoutSessionId);
        lifecycleFence.lockActive(userId);
        BillingCheckoutSession session = lockCheckoutSession(userId, checkoutSessionId);
        if (!validCheckout(session, orderId, amount)) {
            return review(session, null, "CHECKOUT_STATE_MISMATCH");
        }
        if (session.getStatus() == BillingCheckoutStatus.PAID) {
            PaymentTransaction transaction = paymentTransactionRepository.findByProviderOrderId(orderId).orElse(null);
            if (transaction == null || !matchesSession(transaction, session)) {
                return reviewSessionOnly(session, "PAYMENT_TRANSACTION_MISMATCH");
            }
            TopUpPurchase purchase = transaction.getTopUpPurchaseId() == null ? null
                    : purchaseRepository.findById(transaction.getTopUpPurchaseId()).orElse(null);
            if (purchase == null) return reviewSessionOnly(session, "TOP_UP_PURCHASE_MISSING");
            return new OneTimeClaim(OneTimeOutcome.PAID, session.getCheckoutSessionId(),
                    transaction.getPaymentTransactionId(), transaction.getTopUpPurchaseId(), purchase.getCreditAmount());
        }
        if (session.getStatus() == BillingCheckoutStatus.CONFIRMING) {
            return new OneTimeClaim(OneTimeOutcome.RECONCILE, session.getCheckoutSessionId(), null, null, 0L);
        }
        if (session.getStatus() != BillingCheckoutStatus.CREATED) {
            return review(session, null, "CHECKOUT_NOT_CONFIRMABLE");
        }
        if (session.getExpiresAt() == null || !session.getExpiresAt().isAfter(now)) {
            session.expire();
            return new OneTimeClaim(OneTimeOutcome.EXPIRED, session.getCheckoutSessionId(), null, null, 0L);
        }

        TopUpPurchase purchase = purchaseRepository.findByIdempotencyKey(
                        "billing-checkout:" + checkoutSessionId)
                .orElse(null);
        if (purchase == null || !userId.equals(purchase.getUserId())) {
            return reviewSessionOnly(session, "TOP_UP_PURCHASE_MISSING");
        }
        if (!qualifyingPurchase(session, purchase, userId, now)) {
            return reviewSessionOnly(session, "TOP_UP_NOT_ELIGIBLE");
        }

        paymentTransactionRepository.lockIdempotencyKey(orderId);
        PaymentTransaction transaction = paymentTransactionRepository.findByProviderOrderIdForUpdate(orderId)
                .or(() -> paymentTransactionRepository.findByIdempotencyKeyForUpdate(orderId))
                .orElse(null);
        if (transaction != null) {
            if (!matchesSession(transaction, session) || !purchase.getPurchaseId().equals(transaction.getTopUpPurchaseId())) {
                return reviewSessionOnly(session, "PAYMENT_TRANSACTION_MISMATCH");
            }
            if (transaction.getStatus() == PaymentTransactionStatus.PAID) {
                TopUpPurchase paidPurchase = purchaseRepository.findById(transaction.getTopUpPurchaseId()).orElse(null);
                if (paidPurchase == null) return reviewSessionOnly(session, "TOP_UP_PURCHASE_MISSING");
                return new OneTimeClaim(OneTimeOutcome.PAID, session.getCheckoutSessionId(),
                        transaction.getPaymentTransactionId(), transaction.getTopUpPurchaseId(), paidPurchase.getCreditAmount());
            }
            if (transaction.getStatus() == PaymentTransactionStatus.FAILED) {
                if (session.getStatus() != BillingCheckoutStatus.PAID
                        && session.getStatus() != BillingCheckoutStatus.FAILED) {
                    session.markFailed(transaction.getReviewReason());
                }
                return new OneTimeClaim(OneTimeOutcome.FAILED, session.getCheckoutSessionId(),
                        transaction.getPaymentTransactionId(), transaction.getTopUpPurchaseId(), 0L);
            }
            if (transaction.getStatus() == PaymentTransactionStatus.REVIEW_REQUIRED) {
                return review(session, transaction, "PAYMENT_TRANSACTION_TERMINAL");
            }
        } else {
            transaction = paymentTransactionRepository.save(PaymentTransaction.builder()
                    .paymentTransactionId(UUID.randomUUID())
                    .userId(userId)
                    .productCode(session.getProductCode())
                    .status(PaymentTransactionStatus.CREATED)
                    .paymentOrigin(PaymentOrigin.PG)
                    .amountKrw(session.getAmountKrw())
                    .currency(session.getCurrency())
                    .idempotencyKey(orderId)
                    .providerOrderId(orderId)
                    .topUpPurchaseId(purchase.getPurchaseId())
                    .statusChangedAt(now)
                    .build());
        }
        session.beginConfirm();
        return new OneTimeClaim(OneTimeOutcome.CLAIMED, session.getCheckoutSessionId(),
                transaction.getPaymentTransactionId(), purchase.getPurchaseId(), 0L);
    }

    @Transactional
    public OneTimeSettlement settleBillingPayment(
            UUID userId,
            UUID checkoutSessionId,
            String orderId,
            long amount,
            TossPaymentResponse payment,
            LocalDateTime now
    ) {
        requireIds(userId, checkoutSessionId);
        lifecycleFence.lockActive(userId);
        BillingCheckoutSession session = lockCheckoutSession(userId, checkoutSessionId);
        paymentTransactionRepository.lockIdempotencyKey(orderId);
        PaymentTransaction transaction = paymentTransactionRepository.findByProviderOrderIdForUpdate(orderId)
                .orElse(null);
        if (!validCheckout(session, orderId, amount) || transaction == null) {
            return reviewSettlementSessionOnly(session, "PAYMENT_RESPONSE_MISMATCH");
        }
        if (!matchesSession(transaction, session)) {
            return reviewSettlementSessionOnly(session, "PAYMENT_TRANSACTION_MISMATCH");
        }
        if (transaction.getStatus() == PaymentTransactionStatus.PAID) {
            TopUpPurchase paidPurchase = transaction.getTopUpPurchaseId() == null ? null
                    : purchaseRepository.findById(transaction.getTopUpPurchaseId()).orElse(null);
            if (paidPurchase == null) return reviewSettlementSessionOnly(session, "TOP_UP_PURCHASE_MISSING");
            return new OneTimeSettlement(OneTimeOutcome.PAID, session.getCheckoutSessionId(),
                    transaction.getPaymentTransactionId(), transaction.getTopUpPurchaseId(), paidPurchase.getCreditAmount());
        }
        if (!validApprovedPayment(payment, session)) {
            transaction.markReviewRequired("PAYMENT_RESPONSE_MISMATCH", now);
            if (session.getStatus() != BillingCheckoutStatus.PAID) session.markReviewRequired("PAYMENT_RESPONSE_MISMATCH");
            return new OneTimeSettlement(OneTimeOutcome.REVIEW_REQUIRED, session.getCheckoutSessionId(),
                    transaction.getPaymentTransactionId(), transaction.getTopUpPurchaseId(), 0L);
        }
        if (session.getStatus() != BillingCheckoutStatus.CONFIRMING) {
            transaction.markReviewRequired("CHECKOUT_STATE_MISMATCH", now);
            if (session.getStatus() != BillingCheckoutStatus.PAID) session.markReviewRequired("CHECKOUT_STATE_MISMATCH");
            return new OneTimeSettlement(OneTimeOutcome.REVIEW_REQUIRED, session.getCheckoutSessionId(),
                    transaction.getPaymentTransactionId(), transaction.getTopUpPurchaseId(), 0L);
        }
        TopUpPurchase purchase = purchaseRepository.findByIdForUpdate(transaction.getTopUpPurchaseId())
                .orElse(null);
        if (purchase == null || !userId.equals(purchase.getUserId())) {
            transaction.markReviewRequired("TOP_UP_PURCHASE_MISSING", now);
            session.markReviewRequired("TOP_UP_PURCHASE_MISSING");
            return new OneTimeSettlement(OneTimeOutcome.REVIEW_REQUIRED, session.getCheckoutSessionId(),
                    transaction.getPaymentTransactionId(), transaction.getTopUpPurchaseId(), 0L);
        }
        if (!qualifyingPurchase(session, purchase, userId, now)) {
            transaction.markReviewRequired("TOP_UP_NOT_ELIGIBLE", now);
            session.markReviewRequired("TOP_UP_NOT_ELIGIBLE");
            return new OneTimeSettlement(OneTimeOutcome.REVIEW_REQUIRED, session.getCheckoutSessionId(),
                    transaction.getPaymentTransactionId(), transaction.getTopUpPurchaseId(), 0L);
        }
        if (purchase.getPaymentReference() != null && !purchase.getPaymentReference().equals(payment.paymentKey())) {
            transaction.markReviewRequired("PAYMENT_KEY_MISMATCH", now);
            session.markReviewRequired("PAYMENT_KEY_MISMATCH");
            return new OneTimeSettlement(OneTimeOutcome.REVIEW_REQUIRED, session.getCheckoutSessionId(),
                    transaction.getPaymentTransactionId(), transaction.getTopUpPurchaseId(), 0L);
        }
        if (purchase.getStatus() == TopUpPurchaseStatus.PAID) {
            transaction.recordProviderApproval(payment.paymentKey(), payment.receiptUrl());
            transaction.markPaidForTopUp(purchase.getPurchaseId(), now);
            session.markPaid();
            return new OneTimeSettlement(OneTimeOutcome.PAID, session.getCheckoutSessionId(),
                    transaction.getPaymentTransactionId(), transaction.getTopUpPurchaseId(), purchase.getCreditAmount());
        }
        if (purchase.getStatus() != TopUpPurchaseStatus.CREATED) {
            transaction.markReviewRequired("TOP_UP_PURCHASE_TERMINAL", now);
            session.markReviewRequired("TOP_UP_PURCHASE_TERMINAL");
            return new OneTimeSettlement(OneTimeOutcome.REVIEW_REQUIRED, session.getCheckoutSessionId(),
                    transaction.getPaymentTransactionId(), transaction.getTopUpPurchaseId(), 0L);
        }
        purchase.attachPaymentReference(payment.paymentKey());
        CreditEvent event = creditLedgerService.grantTopUp(userId, purchase.getPurchaseId(), purchase.getCreditAmount(), now);
        purchase.markPaid(now);
        transaction.recordProviderApproval(payment.paymentKey(), payment.receiptUrl());
        transaction.markPaidForTopUp(purchase.getPurchaseId(), now);
        session.markPaid();
        return new OneTimeSettlement(OneTimeOutcome.PAID, session.getCheckoutSessionId(),
                transaction.getPaymentTransactionId(), transaction.getTopUpPurchaseId(), event.getRequestedAmount());
    }

    @Transactional
    public void recordBillingTerminal(UUID userId, UUID checkoutSessionId, BillingCheckoutStatus target, String reason) {
        lifecycleFence.lockActive(userId);
        BillingCheckoutSession session = lockCheckoutSession(userId, checkoutSessionId);
        PaymentTransaction transaction = session.getProviderOrderId() == null
                ? null
                : paymentTransactionRepository.findByProviderOrderIdForUpdate(session.getProviderOrderId()).orElse(null);
        if (target == BillingCheckoutStatus.FAILED) {
            if (session.getStatus() != BillingCheckoutStatus.PAID) session.markFailed(reason);
            if (transaction != null && transaction.getStatus() != PaymentTransactionStatus.PAID) {
                transaction.markFailed(reason, now());
            }
        } else if (session.getStatus() != BillingCheckoutStatus.PAID) {
            session.markReviewRequired(reason);
            if (transaction != null && transaction.getStatus() != PaymentTransactionStatus.PAID) {
                transaction.markReviewRequired(reason, now());
            }
        }
    }

    private BillingCheckoutSession lockCheckoutSession(UUID userId, UUID checkoutSessionId) {
        BillingCheckoutSession session = checkoutSessionRepository.findByIdForUpdate(checkoutSessionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!userId.equals(session.getUserId())) throw new BusinessException(ErrorCode.NOT_FOUND);
        return session;
    }

    private static boolean validCheckout(BillingCheckoutSession session, String orderId, long amount) {
        return session.getFlow() == BillingFlow.ONE_TIME_PAYMENT
                && "TOSS".equals(session.getProvider())
                && session.getProductCode().isTopUpProduct()
                && "KRW".equals(session.getCurrency())
                && orderId != null && orderId.equals(session.getProviderOrderId())
                && session.getAmountKrw() == amount;
    }

    private boolean qualifyingPurchase(BillingCheckoutSession session, TopUpPurchase purchase,
                                       UUID userId, LocalDateTime now) {
        if (session.getProductCode() == BillingProductCode.SERVICE_PASS_7000) {
            return purchase.getQualifyingSubscriptionId() == null;
        }
        UUID subscriptionId = purchase.getQualifyingSubscriptionId();
        if (subscriptionId == null) return false;
        Subscription subscription = subscriptionRepository.findByIdForUpdate(subscriptionId).orElse(null);
        return subscription != null && eligibilityService.isEligible(subscription, userId, now);
    }

    private static boolean matchesSession(PaymentTransaction transaction, BillingCheckoutSession session) {
        return session.getUserId().equals(transaction.getUserId())
                && session.getProductCode() == transaction.getProductCode()
                && session.getAmountKrw().equals(transaction.getAmountKrw())
                && session.getCurrency().equals(transaction.getCurrency())
                && session.getProviderOrderId().equals(transaction.getProviderOrderId());
    }

    private static boolean validApprovedPayment(TossPaymentResponse payment, BillingCheckoutSession session) {
        return payment != null && "DONE".equals(payment.status())
                && payment.paymentKey() != null && !payment.paymentKey().isBlank()
                && session.getProviderOrderId().equals(payment.orderId())
                && session.getAmountKrw() == payment.totalAmount()
                && "KRW".equals(payment.currency());
    }

    private OneTimeClaim review(BillingCheckoutSession session, PaymentTransaction transaction, String reason) {
        if (session.getStatus() != BillingCheckoutStatus.PAID) session.markReviewRequired(reason);
        if (transaction != null && transaction.getStatus() != PaymentTransactionStatus.PAID) {
            transaction.markReviewRequired(reason, now());
        }
        return new OneTimeClaim(OneTimeOutcome.REVIEW_REQUIRED, session.getCheckoutSessionId(),
                transaction == null ? null : transaction.getPaymentTransactionId(),
                transaction == null ? null : transaction.getTopUpPurchaseId(), 0L);
    }

    private OneTimeClaim reviewSessionOnly(BillingCheckoutSession session, String reason) {
        if (session.getStatus() != BillingCheckoutStatus.PAID) session.markReviewRequired(reason);
        return new OneTimeClaim(OneTimeOutcome.REVIEW_REQUIRED, session.getCheckoutSessionId(), null, null, 0L);
    }

    private OneTimeSettlement reviewSettlementSessionOnly(BillingCheckoutSession session, String reason) {
        if (session.getStatus() != BillingCheckoutStatus.PAID) session.markReviewRequired(reason);
        return new OneTimeSettlement(OneTimeOutcome.REVIEW_REQUIRED, session.getCheckoutSessionId(), null, null, 0L);
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    private static void requireIds(UUID userId, UUID checkoutSessionId) {
        if (userId == null || checkoutSessionId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
    }

    public enum OneTimeOutcome { CLAIMED, RECONCILE, PAID, FAILED, EXPIRED, REVIEW_REQUIRED }

    public record OneTimeClaim(
            OneTimeOutcome outcome,
            UUID checkoutSessionId,
            UUID paymentTransactionId,
            UUID topUpPurchaseId,
            long grantedCredits
    ) { }

    public record OneTimeSettlement(
            OneTimeOutcome outcome,
            UUID checkoutSessionId,
            UUID paymentTransactionId,
            UUID topUpPurchaseId,
            long grantedCredits
    ) { }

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
            return new TopUpRefundPreparation(refundEvent(purchase), purchase.getRefundAttemptId(), purchase.getPriceKrw(),
                    purchase.getRefundProviderStatus());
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
    public TopUpRefundPreparation markRefundProviderCallStarted(UUID purchaseId, String paymentReference) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        boolean claimed = purchase.getRefundProviderStatus() == TopUpRefundProviderStatus.PREPARED;
        purchase.markRefundProviderCallStarted();
        paymentTransactionRepository.findByTopUpPurchaseIdForUpdate(purchaseId).ifPresent(payment ->
                payment.markReviewRequired("TOP_UP_REFUND_PROVIDER_CALL_STARTED", now()));
        return preparation(purchase, claimed);
    }

    @Transactional
    public TopUpRefundPreparation recordRefundProviderStatus(UUID purchaseId, String paymentReference,
                                                              TopUpRefundProviderStatus providerStatus, String reason) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        purchase.recordRefundProviderStatus(providerStatus, reason);
        return preparation(purchase);
    }

    @Transactional
    public TopUpRefundPreparation recordRefundProviderStatus(UUID purchaseId, String paymentReference,
                                                              UUID expectedAttemptId,
                                                              TopUpRefundProviderStatus providerStatus, String reason) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        requireAttempt(purchase, expectedAttemptId);
        purchase.recordRefundProviderStatus(providerStatus, reason);
        return preparation(purchase);
    }

    @Transactional
    public CreditEvent completeRefund(UUID purchaseId, String paymentReference, LocalDateTime now) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        return completeRefund(purchase, null, now, false);
    }

    @Transactional
    public CreditEvent completeRefund(UUID purchaseId, String paymentReference, UUID expectedAttemptId,
                                      LocalDateTime now) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        return completeRefund(purchase, expectedAttemptId, now, true);
    }

    private CreditEvent completeRefund(TopUpPurchase purchase, UUID expectedAttemptId,
                                       LocalDateTime now, boolean requireExpectedAttempt) {
        if (requireExpectedAttempt) requireAttempt(purchase, expectedAttemptId);
        if (requireExpectedAttempt && purchase.getRefundProviderStatus() != TopUpRefundProviderStatus.SUCCEEDED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        if (purchase.getStatus() == TopUpPurchaseStatus.REFUNDED) return refundEvent(purchase);
        if (purchase.getStatus() != TopUpPurchaseStatus.REFUND_PENDING
                && purchase.getStatus() != TopUpPurchaseStatus.REVIEW_REQUIRED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        CreditEvent event = creditLedgerService.completeTopUpRefund(
                purchase.getUserId(), purchase.getPurchaseId(), purchase.getRefundAttemptId(), now);
        purchase.markRefunded(now);
        paymentTransactionRepository.findByTopUpPurchaseIdForUpdate(purchase.getPurchaseId()).ifPresent(payment ->
                payment.markRefunded(now));
        return event;
    }

    @Transactional
    public CreditEvent compensateRefund(UUID purchaseId, String paymentReference, LocalDateTime now) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        return compensateRefund(purchase, null, now, false);
    }

    @Transactional
    public CreditEvent compensateRefund(UUID purchaseId, String paymentReference, UUID expectedAttemptId,
                                        LocalDateTime now) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        return compensateRefund(purchase, expectedAttemptId, now, true);
    }

    private CreditEvent compensateRefund(TopUpPurchase purchase, UUID expectedAttemptId,
                                         LocalDateTime now, boolean requireExpectedAttempt) {
        if (requireExpectedAttempt) requireAttempt(purchase, expectedAttemptId);
        if (requireExpectedAttempt && purchase.getRefundProviderStatus() != TopUpRefundProviderStatus.FAILED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        if (purchase.getStatus() != TopUpPurchaseStatus.REFUND_PENDING
                && purchase.getStatus() != TopUpPurchaseStatus.REVIEW_REQUIRED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        CreditEvent event = creditLedgerService.compensateTopUpRefund(
                purchase.getUserId(), purchase.getPurchaseId(), purchase.getRefundAttemptId(), now);
        purchase.restorePaidAfterRefundFailure();
        paymentTransactionRepository.findByTopUpPurchaseIdForUpdate(purchase.getPurchaseId()).ifPresent(payment ->
                payment.restorePaidAfterRefundFailure(now));
        return event;
    }

    @Transactional
    public TopUpPurchase markRefundReviewRequired(UUID purchaseId, String paymentReference, String reason) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        if (purchase.getStatus() != TopUpPurchaseStatus.REFUNDED) purchase.markReviewRequired(reason);
        return purchase;
    }

    @Transactional
    public TopUpPurchase markRefundReviewRequired(UUID purchaseId, String paymentReference,
                                                   UUID expectedAttemptId, String reason) {
        TopUpPurchase purchase = lockPurchase(purchaseId, paymentReference);
        requireAttempt(purchase, expectedAttemptId);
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

    private static void requireAttempt(TopUpPurchase purchase, UUID expectedAttemptId) {
        if (expectedAttemptId == null || !expectedAttemptId.equals(purchase.getRefundAttemptId())) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
    }

    @Transactional(readOnly = true)
    public TopUpPurchase findOwnedPurchase(UUID userId, UUID purchaseId) {
        return purchaseRepository.findByPurchaseIdAndUserId(purchaseId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private CreditEvent refundEvent(TopUpPurchase purchase) {
        return eventRepository.findByIdempotencyKey(
                "topup-refund:v1:" + purchase.getPurchaseId() + ":" + purchase.getRefundAttemptId())
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT));
    }

    private TopUpRefundPreparation preparation(TopUpPurchase purchase) {
        return new TopUpRefundPreparation(refundEvent(purchase), purchase.getRefundAttemptId(),
                purchase.getPriceKrw(), purchase.getRefundProviderStatus(), false);
    }

    private TopUpRefundPreparation preparation(TopUpPurchase purchase, boolean providerCallClaimed) {
        return new TopUpRefundPreparation(refundEvent(purchase), purchase.getRefundAttemptId(),
                purchase.getPriceKrw(), purchase.getRefundProviderStatus(), providerCallClaimed);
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
