package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.BillingRenewalAttempt;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The only writer for a successful subscription renewal.  Provider I/O is
 * deliberately outside this service; this class owns the single local
 * transaction that creates the replacement entitlement and settles payment.
 */
@Service
public class SubscriptionRenewalFinalizationService {
    private static final String PROVIDER = "TOSS";
    private static final String CURRENCY = "KRW";

    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionPeriodRepository periodRepository;
    private final BillingRenewalAttemptRepository attemptRepository;
    private final BillingPaymentMethodRepository paymentMethodRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final CreditLedgerService creditLedgerService;
    private final AccountLifecycleFence lifecycleFence;
    private final Clock applicationClock;
    private final TransactionTemplate transactionTemplate;

    public SubscriptionRenewalFinalizationService(
            SubscriptionRepository subscriptionRepository,
            SubscriptionPeriodRepository periodRepository,
            BillingRenewalAttemptRepository attemptRepository,
            BillingPaymentMethodRepository paymentMethodRepository,
            PaymentTransactionRepository paymentTransactionRepository,
            CreditLedgerService creditLedgerService,
            AccountLifecycleFence lifecycleFence,
            Clock applicationClock,
            PlatformTransactionManager transactionManager
    ) {
        this.subscriptionRepository = subscriptionRepository;
        this.periodRepository = periodRepository;
        this.attemptRepository = attemptRepository;
        this.paymentMethodRepository = paymentMethodRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.creditLedgerService = creditLedgerService;
        this.lifecycleFence = lifecycleFence;
        this.applicationClock = applicationClock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public FinalizationResult finalizeSuccess(FinalizationCommand command, TossPaymentResponse response) {
        return transactionTemplate.execute(status -> finalizeInTransaction(command, response));
    }

    private FinalizationResult finalizeInTransaction(FinalizationCommand command, TossPaymentResponse response) {
        lifecycleFence.lock(command.userId());
        BillingRenewalAttempt attempt = attemptRepository.findByIdForUpdate(command.attemptId()).orElse(null);
        if (attempt == null) return FinalizationResult.review(null);
        if (attempt.getStatus() == BillingRenewalAttemptStatus.SUCCEEDED) {
            return FinalizationResult.paid(attempt.getPaymentTransactionId());
        }
        if (attempt.getStatus() == BillingRenewalAttemptStatus.FAILED) {
            return FinalizationResult.review(attempt.getPaymentTransactionId());
        }

        Subscription source = subscriptionRepository.findByIdForUpdate(command.sourceSubscriptionId()).orElse(null);
        PaymentTransaction transaction = paymentTransactionRepository
                .findByProviderOrderIdForUpdate(command.providerOrderId()).orElse(null);
        if (source == null || transaction == null
                || !command.userId().equals(source.getUserId())
                || !command.sourceSubscriptionId().equals(attempt.getSourceSubscriptionId())
                || !command.providerOrderId().equals(attempt.getProviderOrderId())
                || !matchesTransaction(transaction, source, attempt)
                || !isOpenSource(source)
                || !validDone(response, command.providerOrderId(), attempt.getRenewalAmountKrw())) {
            return markReview(attempt, transaction, "RENEWAL_FINALIZE_STATE_MISMATCH");
        }

        if (command.reconciliationClaimToken() != null) {
            if (attempt.getStatus() != BillingRenewalAttemptStatus.REVIEW_REQUIRED
                    || !command.reconciliationClaimToken().equals(attempt.getReconciliationClaimToken())
                    || attempt.getReconciliationAttemptCount() != 1
                    || transaction.getStatus() != PaymentTransactionStatus.REVIEW_REQUIRED) {
                return markReview(attempt, transaction, "RECONCILIATION_FINALIZE_STATE_MISMATCH");
            }
        } else if (attempt.getStatus() != BillingRenewalAttemptStatus.PROCESSING
                || transaction.getStatus() != PaymentTransactionStatus.CREATED) {
            return markReview(attempt, transaction, "RENEWAL_FINALIZE_STATE_MISMATCH");
        }

        if (command.reconciliationClaimToken() == null) {
            BillingPaymentMethod method = paymentMethodRepository.findByIdForUpdate(command.paymentMethodId())
                    .orElse(null);
            if (method == null || !method.isActive() || !command.userId().equals(method.getUserId())
                    || !PROVIDER.equals(method.getProvider()) || !Objects.equals(command.customerKey(), method.getCustomerKey())) {
                return markReview(attempt, transaction, "RENEWAL_FINALIZE_PAYMENT_METHOD_MISMATCH");
            }
        }

        // The database permits only one active subscription per user.  Flush the
        // source transition before inserting the active replacement; the whole
        // method remains inside this transaction, so later failures roll it back.
        source.end(attempt.getOriginalDueAt());
        subscriptionRepository.flush();

        Snapshot snapshot = snapshot(attempt);
        LocalDateTime approvedAt = providerTime(response, now());
        UUID replacementId = UUID.randomUUID();
        Subscription replacement = subscriptionRepository.save(Subscription.builder()
                .subscriptionId(replacementId)
                .userId(command.userId())
                .productCode(source.getProductCode())
                .status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(attempt.getOriginalDueAt())
                .serviceEndAt(attempt.getOriginalDueAt().plusMonths(snapshot.termMonths()))
                .totalPriceKrw(snapshot.amountKrw())
                .monthlyCredits(snapshot.monthlyCredits())
                .termMonths(snapshot.termMonths())
                .periodCount(snapshot.periodCount())
                .refundPerPeriodKrw(snapshot.refundPerPeriodKrw())
                .policyVersion(snapshot.policyVersion())
                .build());

        List<SubscriptionPeriod> periods = new ArrayList<>(snapshot.periodCount());
        for (int index = 1; index <= snapshot.periodCount(); index++) {
            periods.add(SubscriptionPeriod.builder()
                    .subscriptionPeriodId(UUID.randomUUID())
                    .subscriptionId(replacementId)
                    .userId(command.userId())
                    .periodIndex(index)
                    .periodStartAt(attempt.getOriginalDueAt().plusMonths(index - 1L))
                    .periodEndAt(attempt.getOriginalDueAt().plusMonths(index))
                    .status(SubscriptionPeriodStatus.SCHEDULED)
                    .creditAmount(snapshot.monthlyCredits())
                    .refundAmountKrw(snapshot.refundPerPeriodKrw())
                    .build());
        }
        SubscriptionPeriod first = periodRepository.saveAll(periods).getFirst();
        creditLedgerService.grantPlan(command.userId(), replacementId, first.getPeriodIndex(),
                first.getSubscriptionPeriodId(), first.getCreditAmount(), first.getPeriodEndAt(), approvedAt);
        first.markGranted(approvedAt);
        transaction.recordProviderApproval(response.paymentKey(), response.receiptUrl());
        if (command.reconciliationClaimToken() == null) {
            transaction.markPaidForSubscription(replacementId, approvedAt);
            attempt.markSucceeded(transaction.getPaymentTransactionId());
        } else {
            transaction.markPaidFromRenewalReconciliation(replacementId, approvedAt);
            attempt.markReconciledSuccess(command.reconciliationClaimToken(), transaction.getPaymentTransactionId());
        }
        return FinalizationResult.paid(transaction.getPaymentTransactionId());
    }

    private FinalizationResult markReview(BillingRenewalAttempt attempt, PaymentTransaction transaction, String code) {
        attempt.markReviewRequired("REVIEW", code);
        if (transaction != null && transaction.getStatus() != PaymentTransactionStatus.PAID) {
            transaction.markReviewRequired(code, now());
        }
        return FinalizationResult.review(transaction == null ? null : transaction.getPaymentTransactionId());
    }

    private static boolean isOpenSource(Subscription source) {
        return source.getStatus() == SubscriptionStatus.ACTIVE
                && (source.getProductCode() == ProductCode.PRO_MONTHLY
                || source.getProductCode() == ProductCode.PRO_SIX_MONTH);
    }

    private static boolean matchesTransaction(PaymentTransaction transaction, Subscription source,
                                              BillingRenewalAttempt attempt) {
        return source.getUserId().equals(transaction.getUserId())
                && toBillingProduct(source.getProductCode()) == transaction.getProductCode()
                && attempt.getRenewalAmountKrw() != null
                && attempt.getRenewalAmountKrw().equals(transaction.getAmountKrw())
                && CURRENCY.equals(transaction.getCurrency())
                && attempt.getProviderOrderId().equals(transaction.getProviderOrderId());
    }

    private static BillingProductCode toBillingProduct(ProductCode productCode) {
        return productCode == ProductCode.PRO_MONTHLY
                ? BillingProductCode.PRO_MONTHLY : BillingProductCode.PRO_SIX_MONTH;
    }

    private static Snapshot snapshot(BillingRenewalAttempt attempt) {
        if (attempt.getRenewalAmountKrw() == null || attempt.getRenewalMonthlyCredits() == null
                || attempt.getRenewalTermMonths() == null || attempt.getRenewalPeriodCount() == null
                || attempt.getRenewalRefundPerPeriodKrw() == null || attempt.getRenewalPolicyVersion() == null
                || attempt.getRenewalAmountKrw() <= 0 || attempt.getRenewalMonthlyCredits() <= 0
                || attempt.getRenewalTermMonths() <= 0 || attempt.getRenewalPeriodCount() <= 0
                || attempt.getRenewalRefundPerPeriodKrw() < 0 || attempt.getRenewalPolicyVersion().isBlank()) {
            throw new IllegalStateException("renewal snapshot is missing");
        }
        return new Snapshot(attempt.getRenewalAmountKrw(), attempt.getRenewalMonthlyCredits(),
                attempt.getRenewalTermMonths(), attempt.getRenewalPeriodCount(),
                attempt.getRenewalRefundPerPeriodKrw(), attempt.getRenewalPolicyVersion());
    }

    private static boolean validDone(TossPaymentResponse response, String orderId, Long amount) {
        if (response == null || !"DONE".equals(response.status()) || response.paymentKey() == null
                || response.paymentKey().isBlank() || !orderId.equals(response.orderId())
                || amount == null || response.totalAmount() != amount || !CURRENCY.equals(response.currency())) {
            return false;
        }
        return validApprovedAt(response.approvedAt());
    }

    private static LocalDateTime providerTime(TossPaymentResponse response, LocalDateTime fallback) {
        try {
            return LocalDateTime.ofInstant(OffsetDateTime.parse(response.approvedAt()).toInstant(),
                    ApplicationClockConfig.SEOUL_ZONE);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDateTime.ofInstant(Instant.parse(response.approvedAt()), ApplicationClockConfig.SEOUL_ZONE);
            } catch (DateTimeParseException ignoredAgain) {
                return LocalDateTime.parse(response.approvedAt());
            }
        }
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

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    public record FinalizationCommand(
            UUID attemptId,
            UUID sourceSubscriptionId,
            UUID userId,
            UUID paymentMethodId,
            String providerOrderId,
            String customerKey,
            UUID reconciliationClaimToken,
            boolean reconciliation
    ) {
        public FinalizationCommand {
            if (attemptId == null || sourceSubscriptionId == null || userId == null || providerOrderId == null) {
                throw new IllegalArgumentException("renewal finalization identity is required");
            }
            if (reconciliationClaimToken != null && !reconciliation) {
                throw new IllegalArgumentException("reconciliation claim requires reconciliation mode");
            }
        }
    }

    public record FinalizationResult(boolean paid, UUID paymentTransactionId) {
        static FinalizationResult paid(UUID id) { return new FinalizationResult(true, id); }
        static FinalizationResult review(UUID id) { return new FinalizationResult(false, id); }
    }

    private record Snapshot(long amountKrw, long monthlyCredits, int termMonths,
                            int periodCount, long refundPerPeriodKrw, String policyVersion) { }
}
