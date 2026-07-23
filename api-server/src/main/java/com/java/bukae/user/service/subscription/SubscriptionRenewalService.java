package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.BillingRenewalAttempt;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.payment.BillingKeyCipher;
import com.java.bukae.user.service.payment.TossPaymentFailure;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
public class SubscriptionRenewalService {
    private static final String PROVIDER = "TOSS";
    private static final String CURRENCY = "KRW";
    private static final int BATCH_SIZE = 100;
    private static final Duration STALE_PROCESSING = Duration.ofMinutes(10);
    private static final EnumSet<SubscriptionStatus> RENEWABLE =
            EnumSet.of(SubscriptionStatus.ACTIVE);

    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionPeriodRepository periodRepository;
    private final BillingRenewalAttemptRepository attemptRepository;
    private final BillingPaymentMethodRepository paymentMethodRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final CreditLedgerService creditLedgerService;
    private final CreditPolicyCatalogV1 catalog;
    private final TossPaymentsClient tossPaymentsClient;
    private final BillingKeyCipher billingKeyCipher;
    private final AccountLifecycleFence lifecycleFence;
    private final BillingProperties billingProperties;
    private final Clock applicationClock;
    private final TransactionTemplate transactionTemplate;

    public SubscriptionRenewalService(
            SubscriptionRepository subscriptionRepository,
            SubscriptionPeriodRepository periodRepository,
            BillingRenewalAttemptRepository attemptRepository,
            BillingPaymentMethodRepository paymentMethodRepository,
            PaymentTransactionRepository paymentTransactionRepository,
            CreditLedgerService creditLedgerService,
            CreditPolicyCatalogV1 catalog,
            TossPaymentsClient tossPaymentsClient,
            BillingKeyCipher billingKeyCipher,
            AccountLifecycleFence lifecycleFence,
            BillingProperties billingProperties,
            Clock applicationClock,
            PlatformTransactionManager transactionManager
    ) {
        this.subscriptionRepository = subscriptionRepository;
        this.periodRepository = periodRepository;
        this.attemptRepository = attemptRepository;
        this.paymentMethodRepository = paymentMethodRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.creditLedgerService = creditLedgerService;
        this.catalog = catalog;
        this.tossPaymentsClient = tossPaymentsClient;
        this.billingKeyCipher = billingKeyCipher;
        this.lifecycleFence = lifecycleFence;
        this.billingProperties = billingProperties;
        this.applicationClock = applicationClock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** Discovers D0 work, claims due attempts, then performs provider calls outside transactions. */
    public int runOnce() {
        if (!billingProperties.tossEnabled()) return 0;
        LocalDateTime now = now();
        for (SubscriptionRepository.RenewalCandidate candidate
                : subscriptionRepository.findDueRenewalCandidates(now, BATCH_SIZE)) {
            ensureD0Attempt(candidate.getSubscriptionId(), now);
        }

        int processed = 0;
        for (UUID attemptId : dueAttemptIds(now)) {
            if (processAttempt(attemptId).outcome() != Outcome.NOOP) {
                processed++;
            }
        }
        LocalDateTime staleBefore = now.minus(STALE_PROCESSING);
        for (UUID attemptId : staleAttemptIds(staleBefore)) {
            if (recoverStaleAttempt(attemptId, staleBefore).outcome() != Outcome.NOOP) {
                processed++;
            }
        }
        return processed;
    }

    public Result processAttempt(UUID attemptId) {
        if (!billingProperties.tossEnabled()) return Result.noop();
        Work work = claimPending(attemptId);
        if (work == null) return Result.noop();
        if (work.alreadyPaid()) return new Result(Outcome.PAID, work.attemptId(), work.paymentTransactionId());

        try {
            TossPaymentResponse response = tossPaymentsClient.chargeBilling(
                    work.billingKey(), work.customerKey(), work.providerOrderId(),
                    orderName(work.productCode()), work.amountKrw());
            return handleProviderResponse(work, response);
        } catch (TossPaymentFailure failure) {
            if (failure.category() == TossPaymentFailure.Category.UNKNOWN) {
                return querySameOrder(work);
            }
            return finalizeFailure(work, failure.category(), failure.providerCode());
        } catch (RuntimeException failure) {
            return finalizeReview(work, "RENEWAL_RUNTIME_FAILURE");
        }
    }

    /** Recovers a worker crash by querying the existing order; it never charges. */
    public Result recoverStaleAttempt(UUID attemptId, LocalDateTime staleBefore) {
        if (!billingProperties.tossEnabled()) return Result.noop();
        Work work = claimStale(attemptId, staleBefore);
        if (work == null) return Result.noop();
        if (work.alreadyPaid()) {
            return new Result(Outcome.PAID, work.attemptId(), work.paymentTransactionId());
        }
        try {
            return handleProviderResponse(work,
                    tossPaymentsClient.getPaymentByOrderId(work.providerOrderId()));
        } catch (TossPaymentFailure failure) {
            return finalizeReview(work, "STALE_RENEWAL_RECONCILIATION_REQUIRED");
        } catch (RuntimeException failure) {
            return finalizeReview(work, "STALE_RENEWAL_RECONCILIATION_REQUIRED");
        }
    }

    private Result querySameOrder(Work work) {
        try {
            return handleProviderResponse(work,
                    tossPaymentsClient.getPaymentByOrderId(work.providerOrderId()));
        } catch (RuntimeException ignored) {
            return finalizeReview(work, "RENEWAL_RECONCILIATION_REQUIRED");
        }
    }

    private Result handleProviderResponse(Work work, TossPaymentResponse response) {
        if (!matchesProviderIdentity(response, work)) {
            return finalizeReview(work, "RENEWAL_PROVIDER_IDENTITY_MISMATCH");
        }
        if (validDone(response, work)) {
            return finalizeSuccess(work, response);
        }
        if (terminalProviderStatus(response)) {
            return finalizeFailure(work, TossPaymentFailure.Category.PERMANENT,
                    safeProviderStatus(response.status()));
        }
        return finalizeReview(work, "RENEWAL_PROVIDER_RESPONSE_MISMATCH");
    }

    private static boolean matchesProviderIdentity(TossPaymentResponse response, Work work) {
        return response != null
                && work.providerOrderId().equals(response.orderId())
                && response.totalAmount() == work.amountKrw()
                && CURRENCY.equals(response.currency());
    }

    private void ensureD0Attempt(UUID subscriptionId, LocalDateTime now) {
        transactionTemplate.executeWithoutResult(status -> {
            UUID userId = subscriptionRepository.findUserIdBySubscriptionId(subscriptionId).orElse(null);
            if (userId == null) return;
            try {
                lifecycleFence.lockActive(userId);
            } catch (RuntimeException ignored) {
                return;
            }
            Subscription source = subscriptionRepository.findByIdForUpdate(subscriptionId).orElse(null);
            if (source == null || !RENEWABLE.contains(source.getStatus())
                    || !isPro(source.getProductCode()) || source.getServiceEndAt().isAfter(now)) {
                return;
            }
            String logicalKey = logicalKey(source);
            if (attemptRepository.findByLogicalRenewalKeyAndAttemptNumber(logicalKey, 0).isPresent()) {
                return;
            }
            BillingPaymentMethod method = paymentMethodRepository
                    .findActiveByUserIdAndProviderForUpdate(userId, PROVIDER).orElse(null);
            if (method == null) {
                source.end(now);
                return;
            }
            attemptRepository.save(newAttempt(source, method, logicalKey, 0, null));
        });
    }

    private Work claimPending(UUID attemptId) {
        return transactionTemplate.execute(status -> {
            UUID sourceSubscriptionId = attemptRepository.findSourceSubscriptionIdByRenewalAttemptId(attemptId)
                    .orElse(null);
            if (sourceSubscriptionId == null) return null;
            UUID userId = subscriptionRepository.findUserIdBySubscriptionId(sourceSubscriptionId)
                    .orElse(null);
            if (userId == null) return null;
            try {
                lifecycleFence.lockActive(userId);
            } catch (RuntimeException ignored) {
                return null;
            }
            BillingRenewalAttempt attempt = attemptRepository.findByIdForUpdate(attemptId).orElse(null);
            LocalDateTime dueAt = attempt == null ? null
                    : (attempt.getRetryAt() == null ? attempt.getOriginalDueAt() : attempt.getRetryAt());
            if (attempt == null || attempt.getStatus() != BillingRenewalAttemptStatus.PENDING
                    || dueAt.isAfter(now())) {
                return null;
            }
            if (!sourceSubscriptionId.equals(attempt.getSourceSubscriptionId())) return null;
            Subscription source = subscriptionRepository.findByIdForUpdate(attempt.getSourceSubscriptionId())
                    .orElse(null);
            if (source == null || !RENEWABLE.contains(source.getStatus()) || !isPro(source.getProductCode())) {
                attempt.markReviewRequired("REVIEW", "SOURCE_SUBSCRIPTION_NOT_RENEWABLE");
                return null;
            }
            return claimWork(attempt, source, userId, false);
        });
    }

    private Work claimStale(UUID attemptId, LocalDateTime staleBefore) {
        return transactionTemplate.execute(status -> {
            UUID sourceSubscriptionId = attemptRepository.findSourceSubscriptionIdByRenewalAttemptId(attemptId)
                    .orElse(null);
            if (sourceSubscriptionId == null) return null;
            UUID userId = subscriptionRepository.findUserIdBySubscriptionId(sourceSubscriptionId)
                    .orElse(null);
            if (userId == null) return null;
            lifecycleFence.lock(userId);
            BillingRenewalAttempt attempt = attemptRepository.findByIdForUpdate(attemptId).orElse(null);
            if (attempt == null || attempt.getStatus() != BillingRenewalAttemptStatus.PROCESSING
                    || (attempt.getUpdatedAt() != null && attempt.getUpdatedAt().isAfter(staleBefore))) {
                return null;
            }
            if (!sourceSubscriptionId.equals(attempt.getSourceSubscriptionId())) return null;
            Subscription source = subscriptionRepository.findByIdForUpdate(attempt.getSourceSubscriptionId())
                    .orElse(null);
            if (source == null || !isPro(source.getProductCode())) {
                attempt.markReviewRequired("REVIEW", "SOURCE_SUBSCRIPTION_NOT_RECONCILABLE");
                return null;
            }
            PaymentTransaction transaction = paymentTransactionRepository
                    .findByProviderOrderIdForUpdate(attempt.getProviderOrderId()).orElse(null);
            if (transaction == null || !matchesTransaction(transaction, source, attempt)) {
                attempt.markReviewRequired("REVIEW", "RENEWAL_TRANSACTION_MISSING");
                return null;
            }
            if (transaction.getStatus() == PaymentTransactionStatus.FAILED) {
                attempt.markFailed("PERMANENT", "PAYMENT_TRANSACTION_TERMINAL", null);
                return null;
            }
            if (transaction.getStatus() == PaymentTransactionStatus.REVIEW_REQUIRED) {
                attempt.markReviewRequired("REVIEW", "PAYMENT_TRANSACTION_TERMINAL");
                return null;
            }
            BillingPaymentMethod method = paymentMethodRepository.findByIdForUpdate(attempt.getPaymentMethodId())
                    .orElse(null);
            boolean alreadyPaid = transaction.getStatus() == PaymentTransactionStatus.PAID;
            if (alreadyPaid) {
                attempt.reconcilePaid(transaction.getPaymentTransactionId());
            }
            if (!alreadyPaid && (method == null || !method.isActive()
                    || !userId.equals(method.getUserId()) || !PROVIDER.equals(method.getProvider()))) {
                attempt.markReviewRequired("REVIEW", "RENEWAL_PAYMENT_METHOD_MISSING");
                return null;
            }
            return new Work(attempt.getRenewalAttemptId(), attempt.getSourceSubscriptionId(), userId,
                    attempt.getPaymentMethodId(), attempt.getProviderOrderId(), source.getProductCode(),
                    source.getTotalPriceKrw(), method == null ? null : method.getCustomerKey(), null,
                    transaction.getPaymentTransactionId(), alreadyPaid, true);
        });
    }

    private Work claimWork(BillingRenewalAttempt attempt, Subscription source, UUID userId,
                           boolean staleRecovery) {
        paymentTransactionRepository.lockIdempotencyKey(attempt.getProviderOrderId());
        PaymentTransaction transaction = paymentTransactionRepository.findByProviderOrderIdForUpdate(
                        attempt.getProviderOrderId())
                .or(() -> paymentTransactionRepository.findByIdempotencyKeyForUpdate(attempt.getProviderOrderId()))
                .orElse(null);
        if (transaction == null) {
            transaction = paymentTransactionRepository.save(newTransaction(userId, source, attempt));
        } else if (!matchesTransaction(transaction, source, attempt)) {
            attempt.markReviewRequired("REVIEW", "PAYMENT_TRANSACTION_MISMATCH");
            return null;
        }
        if (transaction.getStatus() == PaymentTransactionStatus.PAID) {
            try {
                attempt.reconcilePaid(transaction.getPaymentTransactionId());
            } catch (IllegalStateException terminalAttempt) {
                return null;
            }
            return new Work(attempt.getRenewalAttemptId(), attempt.getSourceSubscriptionId(), userId,
                    attempt.getPaymentMethodId(), attempt.getProviderOrderId(), source.getProductCode(),
                    source.getTotalPriceKrw(), null, null,
                    transaction.getPaymentTransactionId(), true, false);
        }

        BillingPaymentMethod method = paymentMethodRepository.findByIdForUpdate(attempt.getPaymentMethodId())
                .orElse(null);
        if (method == null || !userId.equals(method.getUserId()) || !PROVIDER.equals(method.getProvider())
                || !method.isActive() || method.getCustomerKey() == null || method.getCustomerKey().isBlank()) {
            attempt.markReviewRequired("REVIEW", "BILLING_METHOD_NOT_ACTIVE");
            return null;
        }
        final String billingKey;
        try {
            billingKey = billingKeyCipher.decrypt(method.getBillingKeyCiphertext());
        } catch (RuntimeException failure) {
            method.disable(now());
            source.end(now());
            attempt.markFailed("PERMANENT", "BILLING_KEY_UNAVAILABLE", null);
            return null;
        }
        if (billingKey == null || billingKey.isBlank()) {
            method.disable(now());
            source.end(now());
            attempt.markFailed("PERMANENT", "BILLING_KEY_UNAVAILABLE", null);
            return null;
        }
        if (transaction.getStatus() == PaymentTransactionStatus.FAILED
                || transaction.getStatus() == PaymentTransactionStatus.REVIEW_REQUIRED) {
            attempt.markReviewRequired("REVIEW", "PAYMENT_TRANSACTION_TERMINAL");
            return null;
        }
        attempt.markProcessing();
        return new Work(attempt.getRenewalAttemptId(), attempt.getSourceSubscriptionId(), userId,
                attempt.getPaymentMethodId(), attempt.getProviderOrderId(), source.getProductCode(),
                source.getTotalPriceKrw(), method.getCustomerKey(), billingKey,
                        transaction.getPaymentTransactionId(), false, staleRecovery);
    }

    private Result finalizeSuccess(Work work, TossPaymentResponse response) {
        return transactionTemplate.execute(status -> {
            lifecycleFence.lock(work.userId());
            BillingRenewalAttempt attempt = attemptRepository.findByIdForUpdate(work.attemptId()).orElse(null);
            if (attempt == null) return new Result(Outcome.REVIEW_REQUIRED, work.attemptId(), null);
            if (attempt.getStatus() == BillingRenewalAttemptStatus.SUCCEEDED) {
                return new Result(Outcome.PAID, work.attemptId(), attempt.getPaymentTransactionId());
            }
            if (attempt.getStatus() == BillingRenewalAttemptStatus.FAILED) {
                return new Result(Outcome.FAILED, work.attemptId(), attempt.getPaymentTransactionId());
            }
            Subscription source = subscriptionRepository.findByIdForUpdate(work.sourceSubscriptionId()).orElse(null);
            PaymentTransaction transaction = paymentTransactionRepository
                    .findByProviderOrderIdForUpdate(work.providerOrderId()).orElse(null);
            BillingPaymentMethod method = paymentMethodRepository.findByIdForUpdate(work.paymentMethodId()).orElse(null);
            if (source == null || transaction == null || method == null
                    || !work.userId().equals(method.getUserId()) || !PROVIDER.equals(method.getProvider())
                    || !method.isActive() || !work.customerKey().equals(method.getCustomerKey())
                    || !matchesTransaction(transaction, source, attempt)
                    || transaction.getStatus() != PaymentTransactionStatus.CREATED
                    || !RENEWABLE.contains(source.getStatus())) {
                return markReview(attempt, transaction, "RENEWAL_FINALIZE_STATE_MISMATCH");
            }
            LocalDateTime approvedAt = providerTime(response, now());
            Snapshot snapshot = snapshot(source);
            UUID newSubscriptionId = UUID.randomUUID();
            Subscription replacement = subscriptionRepository.save(Subscription.builder()
                    .subscriptionId(newSubscriptionId).userId(work.userId()).productCode(source.getProductCode())
                    .status(SubscriptionStatus.ACTIVE).serviceStartAt(attempt.getOriginalDueAt())
                    .serviceEndAt(attempt.getOriginalDueAt().plusMonths(snapshot.termMonths()))
                    .totalPriceKrw(snapshot.priceKrw()).monthlyCredits(snapshot.monthlyCredits())
                    .termMonths(snapshot.termMonths()).periodCount(snapshot.periodCount())
                    .refundPerPeriodKrw(snapshot.refundPerPeriodKrw()).policyVersion(source.getPolicyVersion()).build());
            List<SubscriptionPeriod> newPeriods = new ArrayList<>(snapshot.periodCount());
            for (int index = 1; index <= snapshot.periodCount(); index++) {
                newPeriods.add(SubscriptionPeriod.builder()
                        .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(newSubscriptionId).userId(work.userId())
                        .periodIndex(index).periodStartAt(attempt.getOriginalDueAt().plusMonths(index - 1L))
                        .periodEndAt(attempt.getOriginalDueAt().plusMonths(index))
                        .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(snapshot.monthlyCredits())
                        .refundAmountKrw(snapshot.refundPerPeriodKrw()).build());
            }
            List<SubscriptionPeriod> persisted = periodRepository.saveAll(newPeriods);
            SubscriptionPeriod first = persisted.getFirst();
            creditLedgerService.grantPlan(work.userId(), newSubscriptionId, first.getPeriodIndex(),
                    first.getSubscriptionPeriodId(), first.getCreditAmount(), approvedAt);
            first.markGranted(approvedAt);
            transaction.recordProviderApproval(response.paymentKey(), response.receiptUrl());
            transaction.markPaidForSubscription(newSubscriptionId, approvedAt);
            source.end(attempt.getOriginalDueAt());
            attempt.markSucceeded(transaction.getPaymentTransactionId());
            return new Result(Outcome.PAID, work.attemptId(), transaction.getPaymentTransactionId());
        });
    }

    private Result finalizeFailure(Work work, TossPaymentFailure.Category category, String code) {
        return transactionTemplate.execute(status -> {
            lifecycleFence.lock(work.userId());
            BillingRenewalAttempt attempt = attemptRepository.findByIdForUpdate(work.attemptId()).orElse(null);
            if (attempt == null) return Result.noop();
            if (attempt.getStatus() == BillingRenewalAttemptStatus.SUCCEEDED) {
                return new Result(Outcome.PAID, work.attemptId(), attempt.getPaymentTransactionId());
            }
            Subscription source = subscriptionRepository.findByIdForUpdate(work.sourceSubscriptionId()).orElse(null);
            PaymentTransaction transaction = paymentTransactionRepository
                    .findByProviderOrderIdForUpdate(work.providerOrderId()).orElse(null);
            if (transaction != null && transaction.getStatus() != PaymentTransactionStatus.PAID) {
                transaction.markFailed(code, now());
            }
            if (category == TossPaymentFailure.Category.TEMPORARY && attempt.getAttemptNumber() == 0) {
                LocalDateTime retryAt = attempt.getOriginalDueAt().plusDays(1);
                attempt.markFailed("TEMPORARY", code, retryAt);
                if (attemptRepository.findByLogicalRenewalKeyAndAttemptNumber(
                        attempt.getLogicalRenewalKey(), 1).isEmpty() && source != null) {
                    BillingPaymentMethod method = paymentMethodRepository.findByIdForUpdate(attempt.getPaymentMethodId())
                            .orElse(null);
                    if (method != null) {
                        attemptRepository.save(newAttempt(source, method, attempt.getLogicalRenewalKey(), 1, retryAt));
                    }
                }
                return new Result(Outcome.RETRY_SCHEDULED, work.attemptId(),
                        transaction == null ? null : transaction.getPaymentTransactionId());
            }
            if (source != null && RENEWABLE.contains(source.getStatus())) source.end(now());
            BillingPaymentMethod method = paymentMethodRepository.findByIdForUpdate(work.paymentMethodId()).orElse(null);
            if (method != null && method.isActive()) method.disable(now());
            attempt.markFailed(category.name(), code, null);
            return new Result(Outcome.FAILED, work.attemptId(),
                    transaction == null ? null : transaction.getPaymentTransactionId());
        });
    }

    private Result finalizeReview(Work work, String reason) {
        return transactionTemplate.execute(status -> {
            lifecycleFence.lock(work.userId());
            BillingRenewalAttempt attempt = attemptRepository.findByIdForUpdate(work.attemptId()).orElse(null);
            if (attempt == null) return Result.noop();
            if (attempt.getStatus() == BillingRenewalAttemptStatus.SUCCEEDED) {
                return new Result(Outcome.PAID, work.attemptId(), attempt.getPaymentTransactionId());
            }
            if (attempt.getStatus() == BillingRenewalAttemptStatus.FAILED) {
                return new Result(Outcome.FAILED, work.attemptId(), attempt.getPaymentTransactionId());
            }
            PaymentTransaction transaction = paymentTransactionRepository
                    .findByProviderOrderIdForUpdate(work.providerOrderId()).orElse(null);
            if (transaction != null && transaction.getStatus() == PaymentTransactionStatus.PAID) {
                return new Result(Outcome.PAID, work.attemptId(), transaction.getPaymentTransactionId());
            }
            if (transaction != null && transaction.getStatus() == PaymentTransactionStatus.FAILED) {
                return new Result(Outcome.FAILED, work.attemptId(), transaction.getPaymentTransactionId());
            }
            attempt.markReviewRequired("REVIEW", reason);
            if (transaction != null && transaction.getStatus() != PaymentTransactionStatus.PAID) {
                transaction.markReviewRequired(reason, now());
            }
            return new Result(Outcome.REVIEW_REQUIRED, work.attemptId(),
                    transaction == null ? null : transaction.getPaymentTransactionId());
        });
    }

    private Result markReview(BillingRenewalAttempt attempt, PaymentTransaction transaction, String reason) {
        attempt.markReviewRequired("REVIEW", reason);
        if (transaction != null && transaction.getStatus() != PaymentTransactionStatus.PAID) {
            transaction.markReviewRequired(reason, now());
        }
        return new Result(Outcome.REVIEW_REQUIRED, attempt.getRenewalAttemptId(),
                transaction == null ? null : transaction.getPaymentTransactionId());
    }

    private List<UUID> dueAttemptIds(LocalDateTime now) {
        return transactionTemplate.execute(status -> attemptRepository.findDueForUpdateSkipLocked(now, BATCH_SIZE)
                .stream().map(BillingRenewalAttempt::getRenewalAttemptId).toList());
    }

    private List<UUID> staleAttemptIds(LocalDateTime staleBefore) {
        return transactionTemplate.execute(status -> attemptRepository
                .findTop50ByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(BillingRenewalAttemptStatus.PROCESSING, staleBefore)
                .stream().map(BillingRenewalAttempt::getRenewalAttemptId).toList());
    }

    private BillingRenewalAttempt newAttempt(Subscription source, BillingPaymentMethod method,
                                             String logicalKey, int attemptNumber, LocalDateTime retryAt) {
        String providerOrderId = "renewal-" + UUID.randomUUID().toString().replace("-", "");
        return BillingRenewalAttempt.builder().renewalAttemptId(UUID.randomUUID())
                .sourceSubscriptionId(source.getSubscriptionId()).paymentMethodId(method.getPaymentMethodId())
                .logicalRenewalKey(logicalKey).attemptNumber(attemptNumber).providerOrderId(providerOrderId)
                .originalDueAt(source.getServiceEndAt()).retryAt(retryAt)
                .status(BillingRenewalAttemptStatus.PENDING).build();
    }

    private PaymentTransaction newTransaction(UUID userId, Subscription source, BillingRenewalAttempt attempt) {
        return paymentTransactionRepository.save(PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID()).userId(userId)
                .productCode(toBillingProduct(source.getProductCode())).status(PaymentTransactionStatus.CREATED)
                .paymentOrigin(PaymentOrigin.PG).amountKrw(source.getTotalPriceKrw()).currency(CURRENCY)
                .idempotencyKey(attempt.getProviderOrderId()).providerOrderId(attempt.getProviderOrderId())
                .statusChangedAt(now()).build());
    }

    private Snapshot snapshot(Subscription source) {
        if (source.getProductCode() == ProductCode.PRO_MONTHLY) {
            var plan = catalog.proMonthly();
            requireSnapshot(source, plan.priceKrw(), plan.monthlyCredits(), plan.termMonths(), plan.periodCount());
            return new Snapshot(plan.priceKrw(), plan.monthlyCredits(), plan.termMonths(),
                    plan.periodCount(), plan.refundPerPeriodKrw());
        }
        if (source.getProductCode() == ProductCode.PRO_SIX_MONTH) {
            var plan = catalog.proSixMonth();
            requireSnapshot(source, plan.priceKrw(), plan.monthlyCredits(), plan.termMonths(), plan.periodCount());
            return new Snapshot(plan.priceKrw(), plan.monthlyCredits(), plan.termMonths(),
                    plan.periodCount(), plan.refundPerPeriodKrw());
        }
        throw new IllegalStateException("non-Pro subscription cannot renew");
    }

    private static void requireSnapshot(Subscription source, long price, long credits, int months, int periods) {
        if (source.getTotalPriceKrw() != price || source.getMonthlyCredits() != credits
                || source.getTermMonths() != months || source.getPeriodCount() != periods) {
            throw new IllegalStateException("subscription catalog snapshot mismatch");
        }
    }

    private static boolean validDone(TossPaymentResponse response, Work work) {
        return response != null && "DONE".equals(response.status())
                && response.paymentKey() != null && !response.paymentKey().isBlank()
                && work.providerOrderId().equals(response.orderId())
                && response.totalAmount() == work.amountKrw()
                && CURRENCY.equals(response.currency())
                && validApprovedAt(response.approvedAt());
    }

    private static boolean terminalProviderStatus(TossPaymentResponse response) {
        if (response == null || response.status() == null) return false;
        return switch (response.status()) {
            case "FAILED", "CANCELED" -> true;
            default -> false;
        };
    }

    private static String safeProviderStatus(String status) {
        return status == null || status.isBlank() ? "PROVIDER_TERMINAL_FAILURE" : status;
    }

    private static boolean matchesTransaction(PaymentTransaction transaction, Subscription source,
                                              BillingRenewalAttempt attempt) {
        return source.getUserId().equals(transaction.getUserId())
                && toBillingProduct(source.getProductCode()) == transaction.getProductCode()
                && source.getTotalPriceKrw().equals(transaction.getAmountKrw())
                && CURRENCY.equals(transaction.getCurrency())
                && attempt.getProviderOrderId().equals(transaction.getProviderOrderId());
    }

    private static boolean isPro(ProductCode productCode) {
        return productCode == ProductCode.PRO_MONTHLY || productCode == ProductCode.PRO_SIX_MONTH;
    }

    private static BillingProductCode toBillingProduct(ProductCode productCode) {
        return productCode == ProductCode.PRO_MONTHLY
                ? BillingProductCode.PRO_MONTHLY : BillingProductCode.PRO_SIX_MONTH;
    }

    private static String logicalKey(Subscription source) {
        return "renewal:v1:" + source.getSubscriptionId() + ":" + source.getServiceEndAt()
                + ":" + source.getProductCode();
    }

    private static String orderName(ProductCode productCode) {
        return productCode == ProductCode.PRO_MONTHLY ? "Bukae Pro 월간" : "Bukae Pro 6개월";
    }

    private static LocalDateTime providerTime(TossPaymentResponse response, LocalDateTime fallback) {
        if (response.approvedAt() == null || response.approvedAt().isBlank()) return fallback;
        try {
            return LocalDateTime.ofInstant(OffsetDateTime.parse(response.approvedAt()).toInstant(),
                    ApplicationClockConfig.SEOUL_ZONE);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDateTime.ofInstant(Instant.parse(response.approvedAt()), ApplicationClockConfig.SEOUL_ZONE);
            } catch (DateTimeParseException ignoredAgain) {
                try {
                    return LocalDateTime.parse(response.approvedAt());
                } catch (DateTimeParseException ignoredLast) {
                    throw new IllegalArgumentException("invalid provider approval timestamp");
                }
            }
        }
    }

    private static boolean validApprovedAt(String approvedAt) {
        if (approvedAt == null || approvedAt.isBlank()) return false;
        try {
            OffsetDateTime.parse(approvedAt);
            return true;
        } catch (DateTimeParseException ignored) {
            try {
                Instant.parse(approvedAt);
                return true;
            } catch (DateTimeParseException ignoredAgain) {
                try {
                    LocalDateTime.parse(approvedAt);
                    return true;
                } catch (DateTimeParseException ignoredLast) {
                    return false;
                }
            }
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    private record Snapshot(long priceKrw, long monthlyCredits, int termMonths,
                            int periodCount, long refundPerPeriodKrw) { }

    private record Work(UUID attemptId, UUID sourceSubscriptionId, UUID userId, UUID paymentMethodId,
                        String providerOrderId, ProductCode productCode, long amountKrw,
                        String customerKey, String billingKey,
                        UUID paymentTransactionId, boolean alreadyPaid, boolean staleRecovery) { }

    public enum Outcome { PAID, RETRY_SCHEDULED, FAILED, REVIEW_REQUIRED, NOOP }

    public record Result(Outcome outcome, UUID attemptId, UUID paymentTransactionId) {
        static Result noop() {
            return new Result(Outcome.NOOP, null, null);
        }
    }
}
