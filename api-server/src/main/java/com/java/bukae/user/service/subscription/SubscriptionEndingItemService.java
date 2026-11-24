package com.java.bukae.user.service.subscription;

import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionEndingItemService {
    private final SubscriptionRepository subscriptionRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean endGiftIfDue(UUID subscriptionId, LocalDateTime now) {
        Subscription subscription = subscriptionRepository.findByIdForUpdate(subscriptionId).orElse(null);
        if (subscription == null || subscription.getStatus() != SubscriptionStatus.CANCEL_SCHEDULED) return false;
        // An extension can move the boundary after discovery, so use the locked row's current value.
        LocalDateTime giftEndAt = subscription.getGiftDeferredUntil();
        if (giftEndAt == null || giftEndAt.isAfter(now)) return false;
        subscription.end(giftEndAt);
        return true;
    }
}
