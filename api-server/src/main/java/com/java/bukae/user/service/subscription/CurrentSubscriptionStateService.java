package com.java.bukae.user.service.subscription;

import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionRefundProviderStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CurrentSubscriptionStateService {
    private final SubscriptionRepository subscriptionRepository;
    private final BillingRenewalAttemptRepository renewalAttemptRepository;

    public CurrentSubscriptionState state(UUID userId, LocalDateTime now) {
        Optional<Subscription> latest = subscriptionRepository.findTopByUserIdOrderByCreatedAtDesc(userId);
        if (latest.isEmpty()) return CurrentSubscriptionState.BETA;
        Subscription subscription = latest.get();
        if (requiresRecovery(subscription)) return CurrentSubscriptionState.RECOVERY_PENDING;
        if (isInService(subscription, now)) return CurrentSubscriptionState.PRO;
        if (renewalAttemptRepository.existsBySourceSubscriptionIdAndStatusIn(subscription.getSubscriptionId(),
                java.util.Set.of(BillingRenewalAttemptStatus.PENDING, BillingRenewalAttemptStatus.PROCESSING,
                        BillingRenewalAttemptStatus.REVIEW_REQUIRED))) return CurrentSubscriptionState.RECOVERY_PENDING;
        return CurrentSubscriptionState.BETA;
    }

    private boolean isInService(Subscription subscription, LocalDateTime now) {
        return (subscription.getStatus() == SubscriptionStatus.ACTIVE
                || subscription.getStatus() == SubscriptionStatus.CANCEL_SCHEDULED)
                && !now.isBefore(subscription.getServiceStartAt())
                && now.isBefore(subscription.getServiceEndAt());
    }

    private boolean requiresRecovery(Subscription subscription) {
        if (subscription.getStatus() == SubscriptionStatus.REFUND_PENDING
                || subscription.getStatus() == SubscriptionStatus.REVIEW_REQUIRED) return true;
        SubscriptionRefundProviderStatus refund = subscription.getRefundProviderStatus();
        return refund == SubscriptionRefundProviderStatus.CALL_STARTED || refund == SubscriptionRefundProviderStatus.UNKNOWN;
    }
}
