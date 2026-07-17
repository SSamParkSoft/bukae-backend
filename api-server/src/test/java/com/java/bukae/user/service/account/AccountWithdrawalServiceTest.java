package com.java.bukae.user.service.account;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.user.dto.account.WithdrawalCheckResponse;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AccountWithdrawalServiceTest {
    @Mock private UserRepository userRepository;
    @Mock private SubscriptionRepository subscriptionRepository;
    @Mock private PaymentTransactionRepository paymentTransactionRepository;
    @Mock private TopUpPurchaseRepository topUpPurchaseRepository;
    @Mock private ProjectRepository projectRepository;
    @Mock private ProjectWorkflowOutboxRepository projectWorkflowOutboxRepository;
    @Mock private CreditEventRepository creditEventRepository;
    @Mock private AccountLifecycleFence lifecycleFence;

    private AccountWithdrawalService service;
    private UUID userId;

    @BeforeEach
    void setUp() {
        service = new AccountWithdrawalService(
                userRepository, subscriptionRepository, paymentTransactionRepository,
                topUpPurchaseRepository, projectRepository, projectWorkflowOutboxRepository,
                creditEventRepository, lifecycleFence);
        userId = UUID.randomUUID();
    }

    @Test
    void check_whenNoBlockers_isAllowed() {
        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.allowed()).isTrue();
        assertThat(result.code()).isEqualTo("ACCOUNT_WITHDRAWAL_ALLOWED");
        assertThat(result.blockers()).isEmpty();
    }

    @Test
    void check_reportsSubscriptionBlocker() {
        given(subscriptionRepository.existsByUserIdAndStatusIn(eq(userId), anyCollection()))
                .willReturn(true, false);

        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.blockers()).extracting("code").containsExactly("ACTIVE_SUBSCRIPTION");
    }

    @Test
    void check_reportsRefundBlockerAcrossPaymentSources() {
        given(paymentTransactionRepository.existsByUserIdAndStatusIn(eq(userId), anyCollection()))
                .willReturn(true, false);

        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.blockers()).extracting("code").containsExactly("REFUND_IN_PROGRESS");
    }

    @Test
    void check_reportsPaymentProjectAndCreditBlockers() {
        given(topUpPurchaseRepository.existsByUserIdAndStatusIn(eq(userId), anyCollection()))
                .willReturn(false, true);
        given(projectRepository.existsByUserIdAndStatusNotIn(eq(userId), anyCollection())).willReturn(true);
        given(creditEventRepository.existsReservationInProgressByUserId(userId)).willReturn(true);

        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.blockers()).extracting("code").containsExactly(
                "PAYMENT_IN_PROGRESS", "PROJECT_IN_PROGRESS", "CREDIT_RESERVATION_IN_PROGRESS");
    }

    @Test
    void withdraw_rechecksBlockersAfterLockInsteadOfTrustingPriorCheck() {
        User user = User.builder().id(userId).status(UserStatus.ACTIVE).build();
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.of(user));
        given(projectRepository.existsByUserIdAndStatusNotIn(eq(userId), anyCollection()))
                .willReturn(true);

        WithdrawalCheckResponse result = service.withdraw(userId);

        assertThat(result.allowed()).isFalse();
        assertThat(result.code()).isEqualTo("ACCOUNT_WITHDRAWAL_BLOCKED");
        verify(lifecycleFence).lock(userId);
        verify(userRepository).findByIdForUpdate(userId);
    }

    @Test
    void withdraw_whenUserIsNotActive_failsBeforeBlockerQueries() {
        User user = User.builder().id(userId).status(UserStatus.WITHDRAWN).build();
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.of(user));

        assertThatThrownBy(() -> service.withdraw(userId)).isInstanceOf(BusinessException.class);
        verify(subscriptionRepository, never()).existsByUserIdAndStatusIn(eq(userId), anyCollection());
    }
}
