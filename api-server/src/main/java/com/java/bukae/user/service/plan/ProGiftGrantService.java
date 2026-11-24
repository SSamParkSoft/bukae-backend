package com.java.bukae.user.service.plan;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.plan.ProGiftGrantRequest;
import com.java.bukae.user.dto.plan.ProGiftGrantResponse;
import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.plan.ProGiftGrant;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.plan.ProGiftGrantRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;

import static com.java.bukae.config.ApplicationClockConfig.SEOUL_ZONE;

@Service
@RequiredArgsConstructor
public class ProGiftGrantService {
    private static final Set<BillingCheckoutStatus> OPEN_CHECKOUTS = Set.of(
            BillingCheckoutStatus.CREATED, BillingCheckoutStatus.AUTHENTICATED);
    private static final Set<BillingCheckoutStatus> UNRESOLVED_CHECKOUTS = Set.of(
            BillingCheckoutStatus.CONFIRMING, BillingCheckoutStatus.REVIEW_REQUIRED);
    private static final Set<PaymentTransactionStatus> UNRESOLVED_PAYMENTS = Set.of(
            PaymentTransactionStatus.CREATED, PaymentTransactionStatus.REFUND_PENDING,
            PaymentTransactionStatus.REVIEW_REQUIRED);
    private static final Set<SubscriptionStatus> UNRESOLVED_SUBSCRIPTIONS = Set.of(
            SubscriptionStatus.REFUND_PENDING, SubscriptionStatus.REVIEW_REQUIRED);
    private static final Set<BillingRenewalAttemptStatus> UNRESOLVED_RENEWALS = Set.of(
            BillingRenewalAttemptStatus.PENDING, BillingRenewalAttemptStatus.PROCESSING,
            BillingRenewalAttemptStatus.REVIEW_REQUIRED);

    private final UserRepository users;
    private final AccountLifecycleFence lifecycleFence;
    private final ProGiftGrantRepository grants;
    private final SubscriptionRepository subscriptions;
    private final BillingCheckoutSessionRepository checkouts;
    private final PaymentTransactionRepository payments;
    private final BillingRenewalAttemptRepository renewals;
    private final Clock applicationClock;

    /** Grants one calendar month of Pro access or returns the original grant for the same request. */
    @Transactional
    public ProGiftGrantResponse grant(UUID actorId, ProGiftGrantRequest request) {
        if (actorId == null || !users.existsWithStatusAndRole(actorId, UserStatus.ACTIVE, Role.ADMIN)) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        String email = request.email();
        UUID requestId = request.requestId();
        // Request IDs are global. Lock the request before the recipient so competing recipients see the same grant.
        grants.lockRequestId(requestId);
        var existing = grants.findById(requestId);
        var targetId = users.findIdByEmail(email);
        if (existing.isPresent()) {
            ProGiftGrant original = existing.get();
            if (!actorId.equals(original.getGrantedBy()) || targetId.filter(original.getUserId()::equals).isEmpty()) {
                throw new BusinessException(ErrorCode.PRO_GIFT_REQUEST_ID_REUSED);
            }
            return response(original, lifecycleFence.requireActiveForAccountMutation(original.getUserId()).getEmail());
        }

        UUID userId = targetId.orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        // The grant's actor and recipient foreign keys take shared locks. Avoid a recipient row write lock so
        // concurrent grants between two administrators cannot deadlock on those foreign keys.
        User recipient = lifecycleFence.requireActiveForAccountMutation(userId);
        // The account fence serializes financial claims and gifts. The subscription row also fences scheduled ending.
        Subscription paid = subscriptions.findLatestCancellableByUserIdForUpdate(userId).orElse(null);
        LocalDateTime now = LocalDateTime.ofInstant(applicationClock.instant(), SEOUL_ZONE)
                .truncatedTo(ChronoUnit.MICROS);
        requireStableBilling(userId, paid, now);
        if (paid != null && !paid.effectiveServiceEndAt().isAfter(now)) {
            // Billing checks fence due ACTIVE terms. Close a finished cancellation before treating the gift as standalone.
            paid.end(paid.effectiveServiceEndAt());
            paid = null;
        }

        LocalDateTime startsAt = grants.findLatestUnexpired(userId, now)
                .map(ProGiftGrant::getEndsAt)
                .orElse(now);
        if (paid != null && paid.effectiveServiceEndAt().isAfter(startsAt)) {
            startsAt = paid.effectiveServiceEndAt();
        }
        LocalDateTime endsAt = startsAt.plusMonths(1);
        if (paid != null) {
            paid.deferRenewalUntil(endsAt);
        }
        ProGiftGrant grant = grants.save(ProGiftGrant.builder()
                .id(requestId)
                .userId(userId)
                .grantedBy(actorId)
                .startsAt(startsAt)
                .endsAt(endsAt)
                .createdAt(now)
                .build());
        return response(grant, recipient.getEmail());
    }

    private void requireStableBilling(UUID userId, Subscription paid, LocalDateTime now) {
        if (checkouts.existsByUserIdAndStatusInAndExpiresAtAfter(userId, OPEN_CHECKOUTS, now)
                || checkouts.existsByUserIdAndStatusIn(userId, UNRESOLVED_CHECKOUTS)
                || payments.existsByUserIdAndStatusIn(userId, UNRESOLVED_PAYMENTS)
                || subscriptions.existsByUserIdAndStatusIn(userId, UNRESOLVED_SUBSCRIPTIONS)
                || renewals.existsForUserByStatusIn(userId, UNRESOLVED_RENEWALS)
                || isDueOrRenewalRecorded(paid, now)) {
            throw new BusinessException(ErrorCode.PRO_GIFT_BILLING_IN_PROGRESS);
        }
    }

    private boolean isDueOrRenewalRecorded(Subscription paid, LocalDateTime now) {
        // An ACTIVE term may be due before the scheduler creates D0. An existing D0 precludes changing its boundary.
        return paid != null && ((paid.getStatus() == SubscriptionStatus.ACTIVE && !paid.effectiveServiceEndAt().isAfter(now))
                || renewals.existsBySourceSubscriptionIdAndAttemptNumber(paid.getSubscriptionId(), 0));
    }

    private static ProGiftGrantResponse response(ProGiftGrant grant, String email) {
        return new ProGiftGrantResponse(grant.getId(), grant.getUserId(), email,
                grant.getStartsAt().atZone(SEOUL_ZONE).toOffsetDateTime(),
                grant.getEndsAt().atZone(SEOUL_ZONE).toOffsetDateTime());
    }
}
