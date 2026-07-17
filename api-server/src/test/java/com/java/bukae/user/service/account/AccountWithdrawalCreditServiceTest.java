package com.java.bukae.user.service.account;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditBucketType;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.entity.credit.CreditHistory;
import com.java.bukae.user.entity.credit.CreditType;
import com.java.bukae.user.entity.credit.UserCredit;
import com.java.bukae.user.repository.credit.CreditAllocationRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.CreditHistoryRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AccountWithdrawalCreditServiceTest {

    @Mock UserCreditRepository walletRepository;
    @Mock CreditBucketRepository bucketRepository;
    @Mock CreditEventRepository eventRepository;
    @Mock CreditAllocationRepository allocationRepository;
    @Mock CreditHistoryRepository historyRepository;

    @Test
    void close_positiveBalance_closesBucketsAndWritesOneWithdrawalLedger() {
        UUID userId = UUID.randomUUID();
        CreditBucket bucket = bucket(userId, 25L);
        UserCredit wallet = UserCredit.builder().userId(userId).balance(25L).build();
        given(walletRepository.findByIdForUpdate(userId)).willReturn(Optional.of(wallet));
        given(bucketRepository.findByUserIdForUpdate(userId)).willReturn(List.of(bucket));
        given(eventRepository.findByIdempotencyKey("account-withdrawal:v1:" + userId))
                .willReturn(Optional.empty());
        given(eventRepository.save(any(CreditEvent.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(historyRepository.save(any(CreditHistory.class))).willAnswer(invocation -> invocation.getArgument(0));

        AccountWithdrawalCreditService service = service();
        service.close(userId, java.time.Instant.now());

        assertThat(wallet.getBalance()).isZero();
        assertThat(bucket.getAvailableAmount()).isZero();
        ArgumentCaptor<CreditEvent> event = ArgumentCaptor.forClass(CreditEvent.class);
        verify(eventRepository).save(event.capture());
        assertThat(event.getValue().getEventType()).isEqualTo(CreditEventType.ACCOUNT_WITHDRAWAL);
        assertThat(event.getValue().getStatus()).isEqualTo(CreditEventStatus.SETTLED);
        assertThat(event.getValue().getRequestedAmount()).isEqualTo(25L);
        assertThat(event.getValue().getCommittedAmount()).isEqualTo(25L);
        assertThat(event.getValue().getReleasedAmount()).isZero();
        verify(allocationRepository).save(any());
        ArgumentCaptor<CreditHistory> history = ArgumentCaptor.forClass(CreditHistory.class);
        verify(historyRepository).save(history.capture());
        assertThat(history.getValue().getAmount()).isEqualTo(-25L);
        assertThat(history.getValue().getType()).isEqualTo(CreditType.ACCOUNT_WITHDRAWAL);
    }

    @Test
    void close_zeroBalance_doesNotWriteZeroLedgerRows() {
        UUID userId = UUID.randomUUID();
        UserCredit wallet = UserCredit.builder().userId(userId).balance(0L).build();
        given(walletRepository.findByIdForUpdate(userId)).willReturn(Optional.of(wallet));
        given(bucketRepository.findByUserIdForUpdate(userId)).willReturn(List.of());

        service().close(userId, java.time.Instant.now());

        verify(eventRepository, never()).save(any());
        verify(allocationRepository, never()).save(any());
        verify(historyRepository, never()).save(any());
        assertThat(wallet.getBalance()).isZero();
    }

    @Test
    void close_balanceMismatch_abortsBeforeMutatingBuckets() {
        UUID userId = UUID.randomUUID();
        CreditBucket bucket = bucket(userId, 24L);
        UserCredit wallet = UserCredit.builder().userId(userId).balance(25L).build();
        given(walletRepository.findByIdForUpdate(userId)).willReturn(Optional.of(wallet));
        given(bucketRepository.findByUserIdForUpdate(userId)).willReturn(List.of(bucket));

        assertThatThrownBy(() -> service().close(userId, java.time.Instant.now()))
                .isInstanceOf(BusinessException.class);
        assertThat(bucket.getAvailableAmount()).isEqualTo(24L);
        verify(eventRepository, never()).save(any());
    }

    private AccountWithdrawalCreditService service() {
        return new AccountWithdrawalCreditService(
                walletRepository, bucketRepository, eventRepository,
                allocationRepository, historyRepository);
    }

    private CreditBucket bucket(UUID userId, long amount) {
        return CreditBucket.builder()
                .bucketId(UUID.randomUUID()).userId(userId).bucketType(CreditBucketType.BETA)
                .grantKey("beta:" + userId).grantedAmount(amount).availableAmount(amount)
                .reservedAmount(0L).refundHeldAmount(0L)
                .grantedAt(LocalDateTime.now(ZoneOffset.UTC)).build();
    }
}
