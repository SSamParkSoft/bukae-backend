package com.java.bukae.user.service.credit;

import com.java.bukae.user.entity.credit.*;
import com.java.bukae.user.repository.credit.*;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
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

    @Test void reserve_splitsInProvidedPriorityOrderAcrossBucketTypes() {
        UUID userId = UUID.randomUUID();
        CreditBucket beta = bucket(userId, CreditBucketType.BETA, 100L);
        CreditBucket plan = bucket(userId, CreditBucketType.PRO_PLAN, 100L);
        CreditBucket topUp = bucket(userId, CreditBucketType.TOP_UP, 500L);
        CreditReservationService service = reservationService(userId, List.of(beta, plan, topUp));

        service.reserve(userId, 300L, "priority", UUID.randomUUID(), "priority");

        ArgumentCaptor<Iterable<CreditAllocation>> captured = ArgumentCaptor.forClass(Iterable.class);
        verify(allocations(service)).saveAll(captured.capture());
        assertThat(toList(captured.getValue())).extracting(CreditAllocation::getCreditBucketId,
                CreditAllocation::getAllocatedAmount)
                .containsExactly(tuple(beta.getBucketId(), 100L), tuple(plan.getBucketId(), 100L), tuple(topUp.getBucketId(), 100L));
        assertThat(beta.getReservedAmount()).isEqualTo(100L);
        assertThat(plan.getReservedAmount()).isEqualTo(100L);
        assertThat(topUp.getReservedAmount()).isEqualTo(100L);
    }

    @Test void reserve_consumesBetaBeforePlan() {
        UUID userId = UUID.randomUUID();
        CreditBucket beta = bucket(userId, CreditBucketType.BETA, 100L);
        CreditBucket plan = bucket(userId, CreditBucketType.PRO_PLAN, 400L);
        assertSplit(userId, List.of(beta, plan), beta, 100L, plan, 200L);
    }

    @Test void reserve_usesOnlyBetaWhenItCoversCost() {
        UUID userId = UUID.randomUUID();
        CreditBucket beta = bucket(userId, CreditBucketType.BETA, 300L);
        assertSplit(userId, List.of(beta), beta, 300L);
    }

    @Test void reserve_usesOnlyPlanWhenBetaIsEmpty() {
        UUID userId = UUID.randomUUID();
        CreditBucket plan = bucket(userId, CreditBucketType.PRO_PLAN, 300L);
        assertSplit(userId, List.of(plan), plan, 300L);
    }

    @Test void reserve_usesTopUpOnlyAfterExhaustingPlan() {
        UUID userId = UUID.randomUUID();
        CreditBucket plan = bucket(userId, CreditBucketType.PRO_PLAN, 200L);
        CreditBucket topUp = bucket(userId, CreditBucketType.TOP_UP, 500L);
        assertSplit(userId, List.of(plan, topUp), plan, 200L, topUp, 100L);
    }

    @Test void reserve_insufficientAggregateFailsBeforeBucketMutation() {
        UUID userId = UUID.randomUUID();
        CreditBucket beta = bucket(userId, CreditBucketType.BETA, 100L);
        CreditBucket topUp = bucket(userId, CreditBucketType.TOP_UP, 100L);
        CreditReservationService service = reservationService(userId, List.of(beta, topUp));

        assertThatThrownBy(() -> service.reserve(userId, 300L, "insufficient", UUID.randomUUID(), "insufficient"))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class)
                .extracting(error -> ((com.java.bukae.exception.BusinessException) error).getErrorCode())
                .isEqualTo(com.java.bukae.exception.ErrorCode.INSUFFICIENT_CREDIT);
        assertThat(beta.getAvailableAmount()).isEqualTo(100L);
        assertThat(topUp.getAvailableAmount()).isEqualTo(100L);
        assertThat(beta.getReservedAmount() + topUp.getReservedAmount()).isZero();
        verify(allocations(service), never()).saveAll(any());
        verify(events(service), never()).save(any());
        verify(histories(service), never()).save(any());
    }

    private static CreditBucket bucket(UUID userId, CreditBucketType type, long amount) {
        return CreditBucket.builder().bucketId(UUID.randomUUID()).userId(userId).bucketType(type)
                .grantKey(type + ":" + UUID.randomUUID()).grantedAmount(amount).availableAmount(amount)
                .grantedAt(LocalDateTime.now()).build();
    }

    private static void assertSplit(UUID userId, List<CreditBucket> ordered, Object... expected) {
        CreditReservationService service = reservationService(userId, ordered);
        service.reserve(userId, 300L, "priority-" + UUID.randomUUID(), UUID.randomUUID(), "priority");
        ArgumentCaptor<Iterable<CreditAllocation>> captured = ArgumentCaptor.forClass(Iterable.class);
        verify(allocations(service)).saveAll(captured.capture());
        List<org.assertj.core.groups.Tuple> tuples = new ArrayList<>();
        for (int index = 0; index < expected.length; index += 2) {
            tuples.add(tuple(((CreditBucket) expected[index]).getBucketId(), expected[index + 1]));
        }
        assertThat(toList(captured.getValue())).extracting(CreditAllocation::getCreditBucketId,
                CreditAllocation::getAllocatedAmount).containsExactlyElementsOf(tuples);
    }

    private static final Map<CreditReservationService, Repositories> RESERVATION_REPOSITORIES = new IdentityHashMap<>();

    private static CreditReservationService reservationService(UUID userId, List<CreditBucket> ordered) {
        BetaCreditGrantService grant = mock(BetaCreditGrantService.class);
        UserCredit wallet = mock(UserCredit.class);
        UserCreditRepository wallets = mock(UserCreditRepository.class);
        CreditBucketRepository buckets = mock(CreditBucketRepository.class);
        CreditEventRepository events = mock(CreditEventRepository.class);
        CreditAllocationRepository allocations = mock(CreditAllocationRepository.class);
        CreditHistoryRepository histories = mock(CreditHistoryRepository.class);
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        SpendableCreditPoolService pool = mock(SpendableCreditPoolService.class);
        given(grant.ensureGranted(userId)).willReturn(wallet);
        given(events.findByIdempotencyKey(any())).willReturn(Optional.empty());
        given(pool.lock(eq(userId), any())).willReturn(ordered);
        given(events.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        CreditHistory history = mock(CreditHistory.class);
        given(histories.save(any())).willReturn(history);
        CreditReservationService service = new CreditReservationService(
                grant, wallets, buckets, events, allocations, histories, fence, pool);
        RESERVATION_REPOSITORIES.put(service, new Repositories(events, allocations, histories));
        return service;
    }

    private static CreditEventRepository events(CreditReservationService service) { return RESERVATION_REPOSITORIES.get(service).events(); }
    private static CreditAllocationRepository allocations(CreditReservationService service) { return RESERVATION_REPOSITORIES.get(service).allocations(); }
    private static CreditHistoryRepository histories(CreditReservationService service) { return RESERVATION_REPOSITORIES.get(service).histories(); }
    private static List<CreditAllocation> toList(Iterable<CreditAllocation> values) {
        List<CreditAllocation> result = new ArrayList<>(); values.forEach(result::add); return result;
    }
    private record Repositories(CreditEventRepository events, CreditAllocationRepository allocations,
                                CreditHistoryRepository histories) { }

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
            UserCredit wallet=mock(UserCredit.class);
            given(events.findUserIdByEventId(eventId)).willReturn(Optional.of(userId)); given(events.findByIdForUpdate(eventId)).willReturn(Optional.of(event));
            given(wallets.findByIdForUpdate(userId)).willReturn(Optional.of(wallet)); given(allocations.findByCreditEventIdForUpdate(eventId)).willReturn(List.of(allocation));
            given(buckets.findAllByIdForUpdate(List.of(bucketId))).willReturn(List.of(bucket));
            service=new CreditReservationService(mock(BetaCreditGrantService.class),wallets,buckets,events,allocations,mock(CreditHistoryRepository.class),mock(AccountLifecycleFence.class));
        }
    }
}
