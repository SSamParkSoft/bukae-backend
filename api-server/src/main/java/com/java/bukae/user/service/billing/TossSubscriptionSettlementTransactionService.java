package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.CreditLedgerService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TossSubscriptionSettlementTransactionService {
    private static final String PROVIDER = "TOSS";
    private static final String CURRENCY = "KRW";
    private static final EnumSet<SubscriptionStatus> ACTIVE_STATUSES = EnumSet.of(
            SubscriptionStatus.ACTIVE, SubscriptionStatus.CANCEL_SCHEDULED,
            SubscriptionStatus.REFUND_PENDING, SubscriptionStatus.REVIEW_REQUIRED);

    private final BillingCheckoutSessionRepository checkoutSessionRepository;
    private final PaymentTransactionRepository transactionRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionPeriodRepository periodRepository;
    private final CreditLedgerService creditLedgerService;
    private final CreditPolicyCatalogV1 catalog;
    private final AccountLifecycleFence lifecycleFence;
    private final Clock applicationClock;

    @Transactional
    public SettlementResult settle(UUID userId, UUID checkoutSessionId, ApprovedPayment approvedPayment) {
        if (userId == null || checkoutSessionId == null || approvedPayment == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        lifecycleFence.lockActive(userId);
        BillingCheckoutSession session = checkoutSessionRepository.findByIdForUpdate(checkoutSessionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!userId.equals(session.getUserId())) throw new BusinessException(ErrorCode.NOT_FOUND);

        PaymentTransaction transaction = lockProviderOrder(session.getProviderOrderId())
                .orElseGet(() -> transactionRepository.save(newTransaction(userId, session)));
        if (transaction.getStatus() == PaymentTransactionStatus.PAID) {
            if (validSession(session) && matchesSession(transaction, session)) {
                return paid(transaction, catalog.credits(transaction.getProductCode()));
            }
            if (userId.equals(transaction.getUserId())) {
                return review(session, transaction, "PAYMENT_TRANSACTION_MISMATCH");
            }
            return reviewSessionOnly(session, "PAYMENT_TRANSACTION_MISMATCH");
        }
        if (!validSession(session) || session.getStatus() != BillingCheckoutStatus.CONFIRMING) {
            return review(session, transaction, "CHECKOUT_STATE_MISMATCH");
        }

        Snapshot snapshot = snapshot(session.getProductCode());
        if (!validApproval(session, approvedPayment, snapshot)) {
            if (approvedPayment.paymentKey() != null && !approvedPayment.paymentKey().isBlank()) {
                transaction.recordProviderApproval(approvedPayment.paymentKey(), approvedPayment.receiptUrl());
            }
            return review(session, transaction, "PAYMENT_STATE_MISMATCH");
        }
        if (subscriptionRepository.existsByUserIdAndStatusIn(userId, ACTIVE_STATUSES)) {
            if (approvedPayment.paymentKey() != null && !approvedPayment.paymentKey().isBlank()) {
                transaction.recordProviderApproval(approvedPayment.paymentKey(), approvedPayment.receiptUrl());
            }
            return review(session, transaction, "ACTIVE_SUBSCRIPTION_EXISTS");
        }

        LocalDateTime approvedAt = toLocalDateTime(approvedPayment.approvedAt());
        UUID subscriptionId = UUID.randomUUID();
        Subscription subscription = subscriptionRepository.save(Subscription.builder()
                .subscriptionId(subscriptionId)
                .userId(userId)
                .productCode(snapshot.productCode())
                .status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(approvedAt)
                .serviceEndAt(approvedAt.plusMonths(snapshot.termMonths()))
                .totalPriceKrw(snapshot.priceKrw())
                .monthlyCredits(snapshot.monthlyCredits())
                .termMonths(snapshot.termMonths())
                .periodCount(snapshot.periodCount())
                .refundPerPeriodKrw(snapshot.refundPerPeriodKrw())
                .policyVersion(catalog.version())
                .build());

        List<SubscriptionPeriod> periods = new ArrayList<>(snapshot.periodCount());
        for (int index = 1; index <= snapshot.periodCount(); index++) {
            periods.add(SubscriptionPeriod.builder()
                    .subscriptionPeriodId(UUID.randomUUID())
                    .subscriptionId(subscriptionId)
                    .userId(userId)
                    .periodIndex(index)
                    .periodStartAt(approvedAt.plusMonths(index - 1L))
                    .periodEndAt(approvedAt.plusMonths(index))
                    .status(SubscriptionPeriodStatus.SCHEDULED)
                    .creditAmount(snapshot.monthlyCredits())
                    .refundAmountKrw(snapshot.refundPerPeriodKrw())
                    .build());
        }
        List<SubscriptionPeriod> persistedPeriods = periodRepository.saveAll(periods);
        SubscriptionPeriod first = persistedPeriods.getFirst();
        creditLedgerService.grantPlan(userId, subscriptionId, first.getPeriodIndex(),
                first.getSubscriptionPeriodId(), first.getCreditAmount(), first.getPeriodEndAt(), approvedAt);
        first.markGranted(approvedAt);

        transaction.recordProviderApproval(approvedPayment.paymentKey(), approvedPayment.receiptUrl());
        transaction.markPaidForSubscription(subscriptionId, approvedAt);
        session.markPaid();
        return new SettlementResult(SettlementStatus.PAID, transaction.getPaymentTransactionId(), subscriptionId,
                first.getCreditAmount());
    }

    private Optional<PaymentTransaction> lockProviderOrder(String providerOrderId) {
        transactionRepository.lockIdempotencyKey(providerOrderId);
        Optional<PaymentTransaction> byOrder = transactionRepository.findByProviderOrderIdForUpdate(providerOrderId);
        if (byOrder.isPresent()) return byOrder;
        return transactionRepository.findByIdempotencyKeyForUpdate(providerOrderId);
    }

    private PaymentTransaction newTransaction(UUID userId, BillingCheckoutSession session) {
        return PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID())
                .userId(userId)
                .productCode(session.getProductCode())
                .status(PaymentTransactionStatus.CREATED)
                .paymentOrigin(PaymentOrigin.PG)
                .amountKrw(session.getAmountKrw())
                .currency(session.getCurrency())
                .idempotencyKey(session.getProviderOrderId())
                .providerOrderId(session.getProviderOrderId())
                .statusChangedAt(now())
                .build();
    }

    private SettlementResult review(BillingCheckoutSession session, PaymentTransaction transaction, String reason) {
        transaction.markReviewRequired(reason, now());
        if (session.getStatus() != BillingCheckoutStatus.PAID) session.markReviewRequired(reason);
        return new SettlementResult(SettlementStatus.REVIEW_REQUIRED, transaction.getPaymentTransactionId(),
                transaction.getSubscriptionId(), 0L);
    }

    private SettlementResult reviewSessionOnly(BillingCheckoutSession session, String reason) {
        if (session.getStatus() != BillingCheckoutStatus.PAID) session.markReviewRequired(reason);
        return new SettlementResult(SettlementStatus.REVIEW_REQUIRED, null, null, 0L);
    }

    private boolean matchesSession(PaymentTransaction transaction, BillingCheckoutSession session) {
        return session.getUserId().equals(transaction.getUserId())
                && session.getProductCode() == transaction.getProductCode()
                && session.getAmountKrw().equals(transaction.getAmountKrw())
                && session.getCurrency().equals(transaction.getCurrency())
                && session.getProviderOrderId().equals(transaction.getProviderOrderId());
    }

    private boolean validSession(BillingCheckoutSession session) {
        return session.getProvider() != null && PROVIDER.equals(session.getProvider())
                && session.getFlow() == BillingFlow.BILLING_AUTH
                && !session.getProductCode().isTopUpProduct()
                && session.getAmountKrw() != null && session.getCurrency() != null;
    }

    private boolean validApproval(BillingCheckoutSession session, ApprovedPayment payment, Snapshot snapshot) {
        return payment.paymentKey() != null && !payment.paymentKey().isBlank()
                && payment.orderId() != null && session.getProviderOrderId().equals(payment.orderId())
                && payment.amountKrw() == snapshot.priceKrw()
                && snapshot.priceKrw() == session.getAmountKrw()
                && CURRENCY.equals(payment.currency()) && CURRENCY.equals(session.getCurrency())
                && payment.approvedAt() != null;
    }

    private Snapshot snapshot(BillingProductCode productCode) {
        if (productCode == BillingProductCode.PRO_MONTHLY) {
            var plan = catalog.proMonthly();
            return new Snapshot(ProductCode.PRO_MONTHLY, plan.priceKrw(), plan.monthlyCredits(),
                    plan.termMonths(), plan.periodCount(), plan.refundPerPeriodKrw());
        }
        if (productCode == BillingProductCode.PRO_SIX_MONTH) {
            var plan = catalog.proSixMonth();
            return new Snapshot(ProductCode.PRO_SIX_MONTH, plan.priceKrw(), plan.monthlyCredits(),
                    plan.termMonths(), plan.periodCount(), plan.refundPerPeriodKrw());
        }
        throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
    }

    private SettlementResult paid(PaymentTransaction transaction, long grantedCredits) {
        return new SettlementResult(SettlementStatus.PAID, transaction.getPaymentTransactionId(),
                transaction.getSubscriptionId(), grantedCredits);
    }

    private LocalDateTime toLocalDateTime(Instant instant) {
        return LocalDateTime.ofInstant(instant, ApplicationClockConfig.SEOUL_ZONE);
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    private record Snapshot(ProductCode productCode, long priceKrw, long monthlyCredits,
                            int termMonths, int periodCount, long refundPerPeriodKrw) { }

    public enum SettlementStatus { PAID, REVIEW_REQUIRED }

    public record SettlementResult(SettlementStatus status, UUID paymentTransactionId,
                                   UUID subscriptionId, long grantedCredits) { }
}
