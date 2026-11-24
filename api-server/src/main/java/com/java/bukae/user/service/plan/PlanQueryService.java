package com.java.bukae.user.service.plan;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.dto.plan.BetaTrial;
import com.java.bukae.user.dto.plan.UserPlanResponse;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.plan.ProGiftGrant;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.plan.ProGiftGrantRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.SubscriptionProductCatalog;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PlanQueryService {
    private static final Set<SubscriptionStatus> DISPLAYED_STATUSES = Set.of(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.CANCEL_SCHEDULED,
            SubscriptionStatus.REFUND_PENDING,
            SubscriptionStatus.REVIEW_REQUIRED);

    private final UserRepository userRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final ProGiftGrantRepository giftGrantRepository;
    private final CurrentSubscriptionStateService subscriptionStateService;
    private final SubscriptionProductCatalog catalog;
    private final BillingProperties billingProperties;
    private final PlanAccessService planAccessService;
    private final Clock applicationClock;

    @Transactional(readOnly = true)
    public UserPlanResponse get(UUID userId, boolean includeGift) {
        if (userId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        boolean active = user.getStatus() == UserStatus.ACTIVE;
        boolean adminAccess = user.hasAdminAccess();

        LocalDateTime now = LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
        CurrentSubscriptionState state = subscriptionStateService.state(userId, now);
        // The opt-in controls metadata only. Legacy clients still receive the effective access decision.
        ProGiftGrant firstGift = giftGrantRepository.findEarliestUnexpired(userId, now).orElse(null);
        if (state == CurrentSubscriptionState.BETA && firstGift != null && !now.isBefore(firstGift.getStartsAt())) {
            state = CurrentSubscriptionState.PRO;
        }
        Subscription subscription = subscriptionRepository
                .findTopByUserIdAndStatusInOrderByServiceEndAtDesc(userId, DISPLAYED_STATUSES)
                .orElse(null);
        BetaTrial trial = planAccessService.trial(userId);
        boolean pro = state == CurrentSubscriptionState.PRO;
        boolean recovery = state == CurrentSubscriptionState.RECOVERY_PENDING;

        // The old contract may still be awaiting its ending/renewal tick after access has expired.
        boolean giftBlocksPurchase = firstGift != null || (subscription != null && subscription.getGiftDeferredUntil() != null);
        return new UserPlanResponse(
                state == CurrentSubscriptionState.BETA ? "beta" : "pro",
                state,
                active && !giftBlocksPurchase && (adminAccess ? billingProperties.tossAdapterSelected()
                        : state == CurrentSubscriptionState.BETA && billingProperties.purchaseEnabled()),
                subscription == null ? null : subscription(subscription),
                includeGift && firstGift != null ? gift(firstGift, now) : null,
                catalog(),
                trial,
                new UserPlanResponse.Entitlements(
                        active && (adminAccess || !recovery && (pro || trial.available() > 0)),
                        active && (adminAccess || pro), adminAccess));
    }

    /** Back-to-back gifts extend the display window while each admission keeps its own grant ID. */
    private UserPlanResponse.Gift gift(ProGiftGrant first, LocalDateTime now) {
        LocalDateTime endsAt = giftGrantRepository.findLatestUnexpired(first.getUserId(), now)
                .map(ProGiftGrant::getEndsAt).orElse(first.getEndsAt());
        return new UserPlanResponse.Gift(first.getStartsAt(), endsAt);
    }

    private UserPlanResponse.CurrentSubscription subscription(Subscription subscription) {
        boolean scheduled = subscription.getStatus() == SubscriptionStatus.CANCEL_SCHEDULED;
        LocalDateTime serviceEndAt = subscription.effectiveServiceEndAt();
        return new UserPlanResponse.CurrentSubscription(
                subscription.getSubscriptionId(),
                subscription.getProductCode(),
                subscription.getStatus(),
                subscription.getTermMonths(),
                subscription.getServiceStartAt(),
                serviceEndAt,
                scheduled,
                subscription.getCancelRequestedAt(),
                scheduled ? serviceEndAt : null);
    }

    private UserPlanResponse.Catalog catalog() {
        SubscriptionProductCatalog.ProProduct monthly = catalog.proMonthly();
        SubscriptionProductCatalog.ProProduct sixMonth = catalog.proSixMonth();
        return new UserPlanResponse.Catalog(
                catalog.version(),
                new UserPlanResponse.BetaProduct(PlanAccessService.BETA_ANALYSIS_LIMIT),
                new UserPlanResponse.ProProduct(BillingProductCode.PRO_MONTHLY,
                        monthly.priceKrw(), monthly.termMonths()),
                new UserPlanResponse.ProProduct(BillingProductCode.PRO_SIX_MONTH,
                        sixMonth.priceKrw(), sixMonth.termMonths()));
    }
}
