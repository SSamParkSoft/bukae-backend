package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.billing.BillingNotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionCancellationService {
    private static final EnumSet<BillingRenewalAttemptStatus> RENEWAL_BLOCKERS = EnumSet.of(
            BillingRenewalAttemptStatus.PENDING,
            BillingRenewalAttemptStatus.PROCESSING,
            BillingRenewalAttemptStatus.REVIEW_REQUIRED);

    private final SubscriptionRepository subscriptionRepository;
    private final BillingRenewalAttemptRepository renewalAttemptRepository;
    private final AccountLifecycleFence lifecycleFence;
    private final Clock applicationClock;
    private final BillingNotificationService billingNotificationService;

    @Transactional
    public Subscription cancel(UUID userId) {
        if (userId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        lifecycleFence.requireActiveForAccountMutation(userId);
        Subscription subscription = subscriptionRepository.findLatestCancellableByUserIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (subscription.getStatus() == SubscriptionStatus.CANCEL_SCHEDULED) return subscription;
        assertNoRenewalInFlight(subscription.getSubscriptionId());
        try {
            subscription.scheduleCancellation(now());
            billingNotificationService.cancellationRequested(subscription);
        } catch (IllegalStateException exception) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        return subscription;
    }

    @Transactional
    public Subscription cancel(UUID userId, UUID subscriptionId) {
        lifecycleFence.requireActiveForAccountMutation(userId);
        Subscription subscription = ownedForUpdate(userId, subscriptionId);
        if (subscription.getStatus() == SubscriptionStatus.CANCEL_SCHEDULED) return subscription;
        assertNoRenewalInFlight(subscriptionId);
        try {
            subscription.scheduleCancellation(now());
            billingNotificationService.cancellationRequested(subscription);
        } catch (IllegalStateException exception) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        return subscription;
    }

    @Transactional
    public Subscription resume(UUID userId, UUID subscriptionId) {
        lifecycleFence.requireActiveForAccountMutation(userId);
        Subscription subscription = ownedForUpdate(userId, subscriptionId);
        try {
            subscription.resumeCancellation(now());
        } catch (IllegalStateException exception) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        return subscription;
    }

    @Transactional(readOnly = true)
    public Subscription getOwned(UUID userId, UUID subscriptionId) {
        if (userId == null || subscriptionId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return subscriptionRepository.findById(subscriptionId)
                .filter(subscription -> userId.equals(subscription.getUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private Subscription ownedForUpdate(UUID userId, UUID subscriptionId) {
        if (userId == null || subscriptionId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        Subscription subscription = subscriptionRepository.findByIdForUpdate(subscriptionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!userId.equals(subscription.getUserId())) throw new BusinessException(ErrorCode.NOT_FOUND);
        return subscription;
    }

    private void assertNoRenewalInFlight(UUID subscriptionId) {
        if (renewalAttemptRepository.existsBySourceSubscriptionIdAndStatusIn(subscriptionId, RENEWAL_BLOCKERS)) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }
}
