package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.entity.billing.BillingRenewalAttempt;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/**
 * One-order, one-attempt recovery for the known provider-DONE renewal.  The
 * provider query is deliberately outside all local transactions and this
 * service never calls chargeBilling.
 */
@Service
public class SubscriptionRenewalReconciliationService {
    private static final long LEGACY_AMOUNT_KRW = 13_800L;
    private static final String CURRENCY = "KRW";
    private static final String LEGACY_FAILURE_CODE = "RENEWAL_RUNTIME_FAILURE";
    private static final Duration STALE_CLAIM = Duration.ofMinutes(2);

    private final BillingProperties properties;
    private final BillingRenewalAttemptRepository attempts;
    private final SubscriptionRepository subscriptions;
    private final PaymentTransactionRepository paymentTransactions;
    private final AccountLifecycleFence lifecycleFence;
    private final TossPaymentsClient tossPaymentsClient;
    private final SubscriptionRenewalFinalizationService finalizationService;
    private final Clock applicationClock;
    private final TransactionTemplate transactions;

    public SubscriptionRenewalReconciliationService(
            BillingProperties properties,
            BillingRenewalAttemptRepository attempts,
            SubscriptionRepository subscriptions,
            PaymentTransactionRepository paymentTransactions,
            AccountLifecycleFence lifecycleFence,
            TossPaymentsClient tossPaymentsClient,
            SubscriptionRenewalFinalizationService finalizationService,
            Clock applicationClock,
            PlatformTransactionManager transactionManager
    ) {
        this.properties = properties;
        this.attempts = attempts;
        this.subscriptions = subscriptions;
        this.paymentTransactions = paymentTransactions;
        this.lifecycleFence = lifecycleFence;
        this.tossPaymentsClient = tossPaymentsClient;
        this.finalizationService = finalizationService;
        this.applicationClock = applicationClock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public void reconcileConfiguredTarget() {
        String orderId = properties.renewalReconciliationTargetOrderId();
        if (!properties.renewalReconciliationEnabled() || orderId == null || orderId.isBlank()
                || properties.renewalReconciliationMaxAttempts() != 1) return;

        Claim claim = claim(orderId);
        if (claim == null) return;

        TossPaymentResponse response;
        try {
            response = tossPaymentsClient.getPaymentByOrderId(orderId);
        } catch (RuntimeException failure) {
            review(claim, "RECONCILIATION_PROVIDER_QUERY_FAILED");
            return;
        }
        if (!validProviderDone(response, orderId)) {
            review(claim, "RECONCILIATION_PROVIDER_RESPONSE_MISMATCH");
            return;
        }

        SubscriptionRenewalFinalizationService.FinalizationResult result;
        try {
            result = finalizationService.finalizeSuccess(
                    new SubscriptionRenewalFinalizationService.FinalizationCommand(
                            claim.attemptId(), claim.sourceSubscriptionId(), claim.userId(),
                            claim.paymentMethodId(), orderId, null, claim.token(), true), response);
        } catch (RuntimeException failure) {
            review(claim, "RECONCILIATION_FINALIZE_FAILED");
            return;
        }
        if (!result.paid()) {
            review(claim, "RECONCILIATION_FINALIZE_STATE_MISMATCH");
        }
    }

    private Claim claim(String orderId) {
        BillingRenewalAttempt probe = attempts.findByProviderOrderId(orderId).orElse(null);
        if (probe == null) return null;
        UUID sourceId = probe.getSourceSubscriptionId();
        UUID userId = subscriptions.findUserIdBySubscriptionId(sourceId).orElse(null);
        if (userId == null) return null;

        return transactions.execute(status -> {
            // Lock order: lifecycle/account -> attempt -> source -> payment.
            lifecycleFence.lock(userId);
            BillingRenewalAttempt attempt = attempts.findByProviderOrderIdForUpdate(orderId).orElse(null);
            if (attempt == null || !userId.equals(subscriptions.findUserIdBySubscriptionId(
                    attempt.getSourceSubscriptionId()).orElse(null))) return null;
            if (attempt.getReconciliationClaimToken() != null) {
                if (attempt.getReconciliationClaimedAt() != null
                        && attempt.getReconciliationClaimedAt().isBefore(now().minus(STALE_CLAIM))) {
                    attempt.clearReconciliationClaim("RECONCILIATION_STALE_CLAIM_CLEARED");
                }
                return null;
            }
            if (attempt.getStatus() != BillingRenewalAttemptStatus.REVIEW_REQUIRED
                    || !LEGACY_FAILURE_CODE.equals(attempt.getFailureCode())
                    || !orderId.equals(attempt.getProviderOrderId())
                    || attempt.getPaymentTransactionId() != null
                    || attempt.getReconciliationAttemptCount() != 0) {
                return null;
            }
            Subscription source = subscriptions.findByIdForUpdate(attempt.getSourceSubscriptionId()).orElse(null);
            PaymentTransaction transaction = paymentTransactions.findByProviderOrderIdForUpdate(orderId).orElse(null);
            if (!validLegacySnapshot(attempt, source, transaction, userId)) {
                attempt.clearReconciliationClaim("LEGACY_SNAPSHOT_MISMATCH");
                attempt.markReviewRequired("REVIEW", "LEGACY_SNAPSHOT_MISMATCH");
                return null;
            }
            UUID token = UUID.randomUUID();
            if (!attempt.claimReconciliation(token, now())) return null;
            return new Claim(attempt.getRenewalAttemptId(), attempt.getSourceSubscriptionId(), userId,
                    attempt.getPaymentMethodId(), token);
        });
    }

    private boolean validLegacySnapshot(BillingRenewalAttempt attempt, Subscription source,
                                        PaymentTransaction transaction, UUID userId) {
        return source != null && transaction != null
                && source.getUserId().equals(userId)
                && source.getProductCode() == ProductCode.PRO_MONTHLY
                && source.getStatus() == com.java.bukae.user.entity.subscription.SubscriptionStatus.ACTIVE
                && transaction.getStatus() != PaymentTransactionStatus.PAID
                && transaction.getStatus() != PaymentTransactionStatus.FAILED
                && transaction.getStatus() != PaymentTransactionStatus.REFUNDED
                && transaction.getSubscriptionId() == null
                && transaction.getTopUpPurchaseId() == null
                && transaction.getAmountKrw() == LEGACY_AMOUNT_KRW
                && CURRENCY.equals(transaction.getCurrency())
                && userId.equals(transaction.getUserId())
                && orderMatches(attempt, transaction)
                && attempt.getRenewalAmountKrw() != null && attempt.getRenewalAmountKrw() == LEGACY_AMOUNT_KRW
                && equals(attempt.getRenewalMonthlyCredits(), source.getMonthlyCredits())
                && equals(attempt.getRenewalTermMonths(), source.getTermMonths())
                && equals(attempt.getRenewalPeriodCount(), source.getPeriodCount())
                && equals(attempt.getRenewalRefundPerPeriodKrw(), source.getRefundPerPeriodKrw())
                && equals(attempt.getRenewalPolicyVersion(), source.getPolicyVersion())
                && positive(attempt.getRenewalMonthlyCredits())
                && positive(attempt.getRenewalTermMonths())
                && positive(attempt.getRenewalPeriodCount())
                && positive(attempt.getRenewalRefundPerPeriodKrw())
                && attempt.getRenewalPolicyVersion() != null && !attempt.getRenewalPolicyVersion().isBlank();
    }

    private static boolean orderMatches(BillingRenewalAttempt attempt, PaymentTransaction transaction) {
        return attempt.getProviderOrderId().equals(transaction.getProviderOrderId())
                && attempt.getProviderOrderId().equals(transaction.getIdempotencyKey());
    }

    private void review(Claim claim, String code) {
        transactions.executeWithoutResult(status -> attempts.findByIdForUpdate(claim.attemptId())
                .filter(attempt -> claim.token().equals(attempt.getReconciliationClaimToken()))
                .ifPresent(attempt -> {
                    attempt.clearReconciliationClaim(code);
                    attempt.markReviewRequired("REVIEW", code);
                }));
    }

    private static boolean validProviderDone(TossPaymentResponse response, String orderId) {
        return response != null && orderId.equals(response.orderId()) && "DONE".equals(response.status())
                && response.paymentKey() != null && !response.paymentKey().isBlank()
                && response.totalAmount() == LEGACY_AMOUNT_KRW && CURRENCY.equals(response.currency())
                && validApprovedAt(response.approvedAt());
    }

    private static boolean validApprovedAt(String approvedAt) {
        if (approvedAt == null || approvedAt.isBlank()) return false;
        try { OffsetDateTime.parse(approvedAt); return true; }
        catch (DateTimeParseException ignored) {
            try { Instant.parse(approvedAt); return true; }
            catch (DateTimeParseException ignoredAgain) {
                try { LocalDateTime.parse(approvedAt); return true; }
                catch (DateTimeParseException ignoredLast) { return false; }
            }
        }
    }

    private static boolean positive(Number value) { return value != null && value.longValue() > 0; }
    private static boolean equals(Object left, Object right) { return left == null ? right == null : left.equals(right); }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    private record Claim(UUID attemptId, UUID sourceSubscriptionId, UUID userId,
                         UUID paymentMethodId, UUID token) { }
}
