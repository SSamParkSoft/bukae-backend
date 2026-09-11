package com.java.bukae.user.service.credit;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.dto.credit.CreditAccountResponse;
import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditBucketType;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.purchase.TopUpEligibilityService;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CreditAccountQueryService {
    private final UserCreditRepository userCreditRepository;
    private final CreditBucketRepository bucketRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionPeriodRepository periodRepository;
    private final CreditPolicyCatalogV1 catalog;
    private final BillingProperties billingProperties;
    private final TopUpEligibilityService topUpEligibilityService;
    private final BillingRenewalAttemptRepository renewalAttemptRepository;
    private final Clock applicationClock;
    private final CurrentSubscriptionStateService currentSubscriptionStateService;
    private final SpendableCreditPoolService spendableCreditPoolService;

    @Autowired
    public CreditAccountQueryService(UserCreditRepository userCreditRepository, CreditBucketRepository bucketRepository,
                                     SubscriptionRepository subscriptionRepository, SubscriptionPeriodRepository periodRepository,
                                     CreditPolicyCatalogV1 catalog, BillingProperties billingProperties,
                                     TopUpEligibilityService topUpEligibilityService,
                                     BillingRenewalAttemptRepository renewalAttemptRepository, Clock applicationClock,
                                     SpendableCreditPoolService spendableCreditPoolService) {
        this(userCreditRepository, bucketRepository, subscriptionRepository, periodRepository, catalog, billingProperties,
                topUpEligibilityService, renewalAttemptRepository, applicationClock, null, spendableCreditPoolService);
    }

    @Transactional(readOnly = true)
    public CreditAccountResponse getAccount(UUID userId) {
        validateUserId(userId);
        LocalDateTime now = now();
        Optional<Subscription> current = currentSubscription(userId, now);
        CurrentSubscriptionState membershipState = membershipState(userId, now, current);
        List<CreditBucket> buckets = bucketRepository.findByUserId(userId);
        List<CreditBucket> spendable = spendableCreditPoolService.read(userId, now);
        Set<UUID> spendableIds = spendable.stream().map(CreditBucket::getBucketId).collect(Collectors.toSet());

        return new CreditAccountResponse(
                spendable.stream().mapToLong(CreditBucket::getAvailableAmount).sum(),
                planName(membershipState),
                membershipState,
                billingProperties.purchaseEnabled(),
                topUpEligibility(current, membershipState, userId, now),
                current.map(subscription -> subscriptionSnapshot(subscription, now)).orElse(null),
                productCatalog(),
                bucketTotals(buckets, spendableIds),
                nearestExpiry(buckets, now));
    }

    @Transactional(readOnly = true)
    public String getPlanName(UUID userId) {
        validateUserId(userId);
        return planName(membershipState(userId, now(), currentSubscription(userId, now())));
    }

    @Transactional(readOnly = true)
    public CurrentSubscriptionState getMembershipState(UUID userId) {
        validateUserId(userId);
        LocalDateTime now = now();
        return membershipState(userId, now, currentSubscription(userId, now));
    }

    private Optional<Subscription> currentSubscription(UUID userId, LocalDateTime now) {
        Optional<Subscription> latest = subscriptionRepository.findTopByUserIdOrderByCreatedAtDesc(userId);
        if (latest.isEmpty()) return Optional.empty();
        Subscription subscription = latest.get();
        if (isCurrent(subscription, now)) return latest;
        return isGrace(subscription)
                ? latest
                : Optional.empty();
    }

    private boolean isGrace(Subscription subscription) {
        return (subscription.getStatus() == SubscriptionStatus.ACTIVE
                || subscription.getStatus() == SubscriptionStatus.CANCEL_SCHEDULED)
                && renewalAttemptRepository.existsGraceRenewalBySourceSubscriptionId(
                subscription.getSubscriptionId());
    }

    private boolean isCurrent(Subscription subscription, LocalDateTime now) {
        boolean currentStatus = subscription.getStatus() == SubscriptionStatus.ACTIVE
                || subscription.getStatus() == SubscriptionStatus.CANCEL_SCHEDULED
                || subscription.getStatus() == SubscriptionStatus.REFUND_PENDING
                || subscription.getStatus() == SubscriptionStatus.REVIEW_REQUIRED;
        return currentStatus
                && !now.isBefore(subscription.getServiceStartAt())
                && now.isBefore(subscription.getServiceEndAt());
    }

    private CurrentSubscriptionState membershipState(UUID userId, LocalDateTime now, Optional<Subscription> current) {
        if (currentSubscriptionStateService != null) return currentSubscriptionStateService.state(userId, now);
        return current.isPresent() ? CurrentSubscriptionState.PRO : CurrentSubscriptionState.BETA;
    }

    private String planName(CurrentSubscriptionState membershipState) {
        return membershipState == CurrentSubscriptionState.PRO ? "pro" : "beta";
    }

    private CreditAccountResponse.TopUpEligibility topUpEligibility(
            Optional<Subscription> subscription,
            CurrentSubscriptionState membershipState,
            UUID userId,
            LocalDateTime now
    ) {
        if (!billingProperties.purchaseEnabled()) {
            return new CreditAccountResponse.TopUpEligibility(
                    false, CreditAccountResponse.TopUpEligibilityReason.PURCHASE_DISABLED);
        }
        if (membershipState == CurrentSubscriptionState.RECOVERY_PENDING) {
            return new CreditAccountResponse.TopUpEligibility(
                    false, CreditAccountResponse.TopUpEligibilityReason.SUBSCRIPTION_NOT_ELIGIBLE);
        }
        if (subscription.isEmpty()) {
            return new CreditAccountResponse.TopUpEligibility(
                    false, CreditAccountResponse.TopUpEligibilityReason.NO_CURRENT_SUBSCRIPTION);
        }
        boolean eligible = topUpEligibilityService.isEligible(subscription.get(), userId, now);
        return new CreditAccountResponse.TopUpEligibility(
                eligible,
                eligible
                        ? CreditAccountResponse.TopUpEligibilityReason.ELIGIBLE
                        : CreditAccountResponse.TopUpEligibilityReason.SUBSCRIPTION_NOT_ELIGIBLE);
    }

    private CreditAccountResponse.SubscriptionSnapshot subscriptionSnapshot(
            Subscription subscription,
            LocalDateTime now
    ) {
        CreditAccountResponse.CurrentPeriod currentPeriod = periodRepository
                .findBySubscriptionIdOrderByPeriodIndex(subscription.getSubscriptionId()).stream()
                .filter(period -> !now.isBefore(period.getPeriodStartAt()) && now.isBefore(period.getPeriodEndAt()))
                .findFirst()
                .map(this::currentPeriod)
                .orElse(null);
        boolean cancellationScheduled = subscription.getStatus() == SubscriptionStatus.CANCEL_SCHEDULED;
        return new CreditAccountResponse.SubscriptionSnapshot(
                subscription.getSubscriptionId(),
                subscription.getProductCode(),
                subscription.getStatus(),
                subscription.getTermMonths(),
                subscription.getServiceStartAt(),
                subscription.getServiceEndAt(),
                currentPeriod,
                cancellationScheduled,
                subscription.getCancelRequestedAt(),
                cancellationScheduled ? subscription.getServiceEndAt() : null);
    }

    private CreditAccountResponse.CurrentPeriod currentPeriod(SubscriptionPeriod period) {
        return new CreditAccountResponse.CurrentPeriod(
                period.getSubscriptionPeriodId(),
                period.getPeriodIndex(),
                period.getStatus(),
                period.getPeriodStartAt(),
                period.getPeriodEndAt(),
                period.getCreditAmount());
    }

    private CreditAccountResponse.ProductCatalog productCatalog() {
        CreditPolicyCatalogV1.ProMonthlyPlan monthly = catalog.proMonthly();
        CreditPolicyCatalogV1.ProSixMonthPlan sixMonth = catalog.proSixMonth();
        return new CreditAccountResponse.ProductCatalog(
                catalog.version(),
                new CreditAccountResponse.BetaProduct(catalog.beta().initialCredits()),
                new CreditAccountResponse.ProProduct(
                        ProductCode.PRO_MONTHLY, monthly.priceKrw(), monthly.monthlyCredits(), monthly.termMonths(),
                        monthly.periodCount(), monthly.refundPerPeriodKrw(), monthly.creditValidity()),
                new CreditAccountResponse.ProProduct(
                        ProductCode.PRO_SIX_MONTH, sixMonth.priceKrw(), sixMonth.monthlyCredits(), sixMonth.termMonths(),
                        sixMonth.periodCount(), sixMonth.refundPerPeriodKrw(), sixMonth.creditValidity()),
                new CreditAccountResponse.TopUpProduct(
                        catalog.topUp().priceKrw(), catalog.topUp().credits(), catalog.topUp().creditValidity()));
    }

    private CreditAccountResponse.BucketTotals bucketTotals(List<CreditBucket> buckets, Set<UUID> spendableIds) {
        Map<CreditBucketType, long[]> totals = new EnumMap<>(CreditBucketType.class);
        for (CreditBucketType type : CreditBucketType.values()) totals.put(type, new long[3]);
        for (CreditBucket bucket : buckets) {
            long[] total = totals.get(bucket.getBucketType());
            if (spendableIds.contains(bucket.getBucketId())) total[0] += bucket.getAvailableAmount();
            total[1] += bucket.getReservedAmount();
            total[2] += bucket.getRefundHeldAmount();
        }
        return new CreditAccountResponse.BucketTotals(
                bucketAmounts(totals.get(CreditBucketType.BETA)),
                bucketAmounts(totals.get(CreditBucketType.PRO_PLAN)),
                bucketAmounts(totals.get(CreditBucketType.TOP_UP)));
    }

    private CreditAccountResponse.BucketAmounts bucketAmounts(long[] amounts) {
        return new CreditAccountResponse.BucketAmounts(amounts[0], amounts[1], amounts[2]);
    }

    private LocalDateTime nearestExpiry(List<CreditBucket> buckets, LocalDateTime now) {
        return buckets.stream()
                .filter(bucket -> bucket.getAvailableAmount() > 0
                        || bucket.getReservedAmount() > 0
                        || bucket.getRefundHeldAmount() > 0)
                .map(CreditBucket::getExpiresAt)
                .filter(expiry -> expiry != null && expiry.isAfter(now))
                .min(LocalDateTime::compareTo)
                .orElse(null);
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    private void validateUserId(UUID userId) {
        if (userId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
    }
}
