package com.java.bukae.user.service.purchase;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TopUpEligibilityService {
    private final SubscriptionRepository subscriptionRepository;
    private final BillingRenewalAttemptRepository renewalAttemptRepository;

    public Subscription requireEligibleForUpdate(UUID userId, LocalDateTime now) {
        if (userId == null || now == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        Subscription subscription = subscriptionRepository.findTopUpQualifyingByUserIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TOP_UP_NOT_ELIGIBLE));
        if (!isEligible(subscription, userId, now)) {
            throw new BusinessException(ErrorCode.TOP_UP_NOT_ELIGIBLE);
        }
        return subscription;
    }

    public boolean isEligible(Subscription subscription, UUID userId, LocalDateTime now) {
        if (subscription == null || userId == null || now == null || !userId.equals(subscription.getUserId())) return false;
        boolean allowedStatus = subscription.getStatus() == SubscriptionStatus.ACTIVE
                || subscription.getStatus() == SubscriptionStatus.CANCEL_SCHEDULED;
        if (!allowedStatus || now.isBefore(subscription.getServiceStartAt())
                || !now.isBefore(subscription.getServiceEndAt())) {
            return false;
        }
        return !renewalAttemptRepository.existsBySourceSubscriptionIdAndStatusIn(
                subscription.getSubscriptionId(), java.util.EnumSet.of(
                        BillingRenewalAttemptStatus.PENDING,
                        BillingRenewalAttemptStatus.PROCESSING,
                        BillingRenewalAttemptStatus.FAILED,
                        BillingRenewalAttemptStatus.REVIEW_REQUIRED));
    }
}
