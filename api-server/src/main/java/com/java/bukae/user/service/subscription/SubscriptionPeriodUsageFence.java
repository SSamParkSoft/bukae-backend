package com.java.bukae.user.service.subscription;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionPeriodUsageFence {
    private final CreditEventRepository eventRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionPeriodRepository periodRepository;

    public LockedUsage lock(UUID eventId) {
        CreditEventRepository.SettlementContext context = eventRepository.findSettlementContext(eventId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        SubscriptionPeriodRepository.UsagePeriodCandidate candidate = periodRepository
                .findUsagePeriod(context.getUserId(), context.getReservedAt()).orElse(null);
        if (candidate == null) {
            return new LockedUsage(context.getEventId(), context.getUserId(), context.getReservedAt(), null);
        }
        Subscription subscription = subscriptionRepository.findByIdForUpdate(candidate.getSubscriptionId())
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT));
        SubscriptionPeriod period = periodRepository.findByIdForUpdate(candidate.getPeriodId())
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT));
        if (!Objects.equals(subscription.getUserId(), context.getUserId())
                || !Objects.equals(period.getSubscriptionId(), subscription.getSubscriptionId())
                || context.getReservedAt().isBefore(period.getPeriodStartAt())
                || !context.getReservedAt().isBefore(period.getPeriodEndAt())) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        return new LockedUsage(context.getEventId(), context.getUserId(), context.getReservedAt(), period);
    }

    public void revalidate(CreditEvent event, LockedUsage usage) {
        if (!Objects.equals(event.getEventId(), usage.eventId())
                || !Objects.equals(event.getUserId(), usage.userId())) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
    }

    public void markUsed(LockedUsage usage, CreditEvent event) {
        if (usage.period() != null && event.getCommittedAmount() > 0) {
            usage.period().markUsed(usage.reservedAt());
        }
    }

    public record LockedUsage(UUID eventId, UUID userId, LocalDateTime reservedAt, SubscriptionPeriod period) { }
}
