package com.java.bukae.user.service.credit;

import com.java.bukae.user.entity.credit.*;
import com.java.bukae.user.repository.credit.*;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.subscription.SubscriptionPeriodUsageFence;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

class CreditReservationSettlementTest {
    @Test void fullReservationWithZeroAvailable_commitsRecordedAllocation() {
        Fixture f = new Fixture(100, 100, 0, 100);
        CreditEvent settled = f.service.settle(f.event.getEventId(), 100, CreditSettlementReason.SUCCESS);
        assertThat(settled.getCommittedAmount()).isEqualTo(100);
        assertThat(settled.getSettlementReason()).isEqualTo(CreditSettlementReason.SUCCESS);
        assertThat(f.bucket.getAvailableAmount()).isZero();
        assertThat(f.bucket.getReservedAmount()).isZero();
    }

    @Test void underReservedRecordedAllocation_hardStopsWithoutPartialMutation() {
        Fixture f = new Fixture(100, 100, 0, 50);
        assertThatThrownBy(() -> f.service.settle(f.event.getEventId(), 100, CreditSettlementReason.SUCCESS))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class);
        assertThat(f.event.getCommittedAmount()).isZero();
        assertThat(f.bucket.getAvailableAmount()).isZero();
        assertThat(f.bucket.getReservedAmount()).isEqualTo(50);
    }

    private static final class Fixture {
        final UUID userId = UUID.randomUUID();
        final CreditEvent event; final CreditBucket bucket; final CreditReservationService service;
        Fixture(long requested, long allocated, long available, long reserved) {
            UUID eventId=UUID.randomUUID(), bucketId=UUID.randomUUID();
            event=CreditEvent.builder().eventId(eventId).userId(userId).eventType(CreditEventType.RESERVATION)
                    .status(CreditEventStatus.RESERVED).requestedAmount(requested).balanceSnapshot(0L)
                    .idempotencyKey("k"+eventId).description("test").build();
            bucket=CreditBucket.builder().bucketId(bucketId).userId(userId).bucketType(CreditBucketType.TOP_UP)
                    .grantKey("topup:"+bucketId).grantedAmount(100L).availableAmount(available).reservedAmount(reserved)
                    .grantedAt(LocalDateTime.now()).build();
            CreditAllocation allocation=CreditAllocation.builder().allocationId(UUID.randomUUID()).userId(userId)
                    .creditEventId(eventId).creditBucketId(bucketId).allocatedAmount(allocated).build();
            CreditEventRepository events=mock(CreditEventRepository.class); UserCreditRepository wallets=mock(UserCreditRepository.class);
            CreditBucketRepository buckets=mock(CreditBucketRepository.class); CreditAllocationRepository allocations=mock(CreditAllocationRepository.class);
            SubscriptionPeriodUsageFence fence=mock(SubscriptionPeriodUsageFence.class); UserCredit wallet=mock(UserCredit.class);
            given(events.findUserIdByEventId(eventId)).willReturn(Optional.of(userId)); given(events.findByIdForUpdate(eventId)).willReturn(Optional.of(event));
            given(wallets.findByIdForUpdate(userId)).willReturn(Optional.of(wallet)); given(allocations.findByCreditEventIdForUpdate(eventId)).willReturn(List.of(allocation));
            given(buckets.findAllByIdForUpdate(List.of(bucketId))).willReturn(List.of(bucket));
            given(fence.lock(eventId)).willReturn(new SubscriptionPeriodUsageFence.LockedUsage(eventId,userId,LocalDateTime.now(),null));
            service=new CreditReservationService(mock(BetaCreditGrantService.class),wallets,buckets,events,allocations,mock(CreditHistoryRepository.class),fence,mock(AccountLifecycleFence.class));
        }
    }
}
