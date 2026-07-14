package com.java.bukae.user.service.purchase;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TopUpEligibilityService {
    private final SubscriptionRepository subscriptionRepository;

    public Subscription requireEligibleForUpdate(UUID userId, LocalDateTime now) {
        if (userId == null || now == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        Subscription subscription = subscriptionRepository.findTopUpQualifyingByUserIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.TOP_UP_NOT_ELIGIBLE));
        boolean allowedStatus = subscription.getStatus() == SubscriptionStatus.ACTIVE
                || subscription.getStatus() == SubscriptionStatus.CANCEL_SCHEDULED;
        if (!allowedStatus || now.isBefore(subscription.getServiceStartAt())
                || !now.isBefore(subscription.getServiceEndAt())) {
            throw new BusinessException(ErrorCode.TOP_UP_NOT_ELIGIBLE);
        }
        return subscription;
    }
}
