package com.java.bukae.user.service.credit;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.credit.UserCredit;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditHistory;
import com.java.bukae.user.entity.credit.CreditType;
import com.java.bukae.user.entity.credit.CreditStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.CreditAllocationRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.CreditHistoryRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import org.mockito.InOrder;

@ExtendWith(MockitoExtension.class)
class BetaCreditGrantServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private UserCreditRepository userCreditRepository;
    @Mock
    private CreditBucketRepository creditBucketRepository;
    @Mock
    private CreditEventRepository creditEventRepository;
    @Mock
    private CreditAllocationRepository creditAllocationRepository;
    @Mock
    private CreditHistoryRepository creditHistoryRepository;
    @Mock
    private CreditPolicyCatalogV1 creditPolicyCatalog;

    @Test
    void ineligibleUser_getsOnlyZeroWallet() {
        BetaCreditGrantService service = service();
        UUID userId = UUID.randomUUID();
        UserCredit wallet = wallet(userId);
        User user = user(userId, false, UserStatus.ACTIVE);
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.of(user));
        given(userCreditRepository.insertIfAbsent(userId)).willReturn(1);
        given(userCreditRepository.findByIdForUpdate(userId)).willReturn(Optional.of(wallet));

        assertThat(service.ensureGranted(userId)).isSameAs(wallet);

        verify(userCreditRepository).insertIfAbsent(userId);
        verify(userCreditRepository).findByIdForUpdate(userId);
        verify(userRepository, never()).findBetaInitialGrantEligible(userId);
        verifyNoInteractions(creditBucketRepository, creditEventRepository,
                creditAllocationRepository, creditHistoryRepository, creditPolicyCatalog);
        InOrder lockOrder = inOrder(userRepository, userCreditRepository);
        lockOrder.verify(userRepository).findByIdForUpdate(userId);
        lockOrder.verify(userCreditRepository).insertIfAbsent(userId);
        lockOrder.verify(userCreditRepository).findByIdForUpdate(userId);
    }

    @Test
    void userLockFailure_failsClosedBeforeWalletMutation() {
        BetaCreditGrantService service = service();
        UUID userId = UUID.randomUUID();
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.ensureGranted(userId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INTERNAL_SERVER_ERROR);

        verify(userCreditRepository, never()).insertIfAbsent(userId);
        verify(userCreditRepository, never()).findByIdForUpdate(userId);
        verifyNoInteractions(creditBucketRepository, creditEventRepository,
                creditAllocationRepository, creditHistoryRepository, creditPolicyCatalog);
    }

    @Test
    void nullUserId_isRejectedBeforeEligibilityLookup() {
        BetaCreditGrantService service = service();

        assertThatThrownBy(() -> service.ensureGranted(null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);

        verifyNoInteractions(userRepository, userCreditRepository, creditBucketRepository,
                creditEventRepository, creditAllocationRepository, creditHistoryRepository,
                creditPolicyCatalog);
    }

    @Test
    void eligibleUser_getsTheFirstBetaGrant() {
        BetaCreditGrantService service = service();
        UUID userId = UUID.randomUUID();
        UserCredit wallet = wallet(userId);
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.of(user(userId, true, UserStatus.ACTIVE)));
        given(userCreditRepository.insertIfAbsent(userId)).willReturn(1);
        given(userCreditRepository.findByIdForUpdate(userId)).willReturn(Optional.of(wallet));
        given(creditBucketRepository.existsByGrantKey("beta:v1:" + userId)).willReturn(false);
        given(creditPolicyCatalog.beta()).willReturn(new CreditPolicyCatalogV1.BetaPlan(3_000L));
        given(creditHistoryRepository.save(any(CreditHistory.class))).willReturn(
                CreditHistory.builder()
                        .id(1L)
                        .userId(userId)
                        .type(CreditType.EVENT)
                        .status(CreditStatus.SUCCESS)
                        .amount(3_000L)
                        .balanceSnapshot(3_000L)
                        .build());

        assertThat(service.ensureGranted(userId)).isSameAs(wallet);

        assertThat(wallet.getBalance()).isEqualTo(3_000L);
        verify(creditBucketRepository).save(any(CreditBucket.class));
        verify(creditEventRepository).save(any(CreditEvent.class));
        verify(creditAllocationRepository).save(any());
        verify(creditHistoryRepository).save(any(CreditHistory.class));
    }

    @Test
    void existingBetaGrant_isIdempotent() {
        BetaCreditGrantService service = service();
        UUID userId = UUID.randomUUID();
        UserCredit wallet = UserCredit.builder().userId(userId).balance(3_000L).build();
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.of(user(userId, true, UserStatus.ACTIVE)));
        given(userCreditRepository.insertIfAbsent(userId)).willReturn(0);
        given(userCreditRepository.findByIdForUpdate(userId)).willReturn(Optional.of(wallet));
        given(creditBucketRepository.existsByGrantKey("beta:v1:" + userId)).willReturn(true);

        assertThat(service.ensureGranted(userId)).isSameAs(wallet);

        assertThat(wallet.getBalance()).isEqualTo(3_000L);
        verify(creditBucketRepository, never()).save(any());
        verifyNoInteractions(creditEventRepository, creditAllocationRepository,
                creditHistoryRepository, creditPolicyCatalog);
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = {"BANNED", "WITHDRAWN"})
    void inactiveUser_failsClosedBeforeWalletMutation(UserStatus status) {
        BetaCreditGrantService service = service();
        UUID userId = UUID.randomUUID();
        given(userRepository.findByIdForUpdate(userId))
                .willReturn(Optional.of(user(userId, true, status)));

        assertThatThrownBy(() -> service.ensureGranted(userId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ACCESS_DENIED);

        verifyNoInteractions(userCreditRepository, creditBucketRepository, creditEventRepository,
                creditAllocationRepository, creditHistoryRepository, creditPolicyCatalog);
    }

    private BetaCreditGrantService service() {
        return new BetaCreditGrantService(userRepository, userCreditRepository, creditBucketRepository,
                creditEventRepository, creditAllocationRepository, creditHistoryRepository, creditPolicyCatalog);
    }

    private UserCredit wallet(UUID userId) {
        return UserCredit.builder().userId(userId).balance(0L).build();
    }

    private User user(UUID userId, boolean eligible, UserStatus status) {
        User user = User.builder().id(userId).status(status).build();
        if (!eligible) {
            user.markBetaInitialGrantIneligible();
        }
        return user;
    }
}
