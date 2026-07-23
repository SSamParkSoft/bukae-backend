package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.service.payment.SubscriptionRefundPort;
import com.java.bukae.user.service.payment.RefundOutcome;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionRefundProviderStatus;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class SubscriptionRefundApplicationServiceTest {
    @Test
    void disabledPort_shouldFailBeforeDatabasePreparation() {
        SubscriptionRefundTransactionService transactions = mock(SubscriptionRefundTransactionService.class);
        SubscriptionRefundPort port = mock(SubscriptionRefundPort.class);
        when(port.enabled()).thenReturn(false);
        Clock clock = Clock.fixed(Instant.parse("2026-07-14T01:00:00Z"), ApplicationClockConfig.SEOUL_ZONE);
        SubscriptionRefundApplicationService service =
                new SubscriptionRefundApplicationService(transactions, port, clock);

        assertThatThrownBy(() -> service.requestRefund(UUID.randomUUID()))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.SUBSCRIPTION_REFUND_DISABLED);
        verifyNoInteractions(transactions);
    }

    @Test
    void providerSuccessFinalizeFailure_shouldReconcileDatabaseOnlyWithoutSecondRefundOrCompensation() {
        SubscriptionRefundTransactionService transactions = mock(SubscriptionRefundTransactionService.class);
        SubscriptionRefundPort port = mock(SubscriptionRefundPort.class);
        when(port.enabled()).thenReturn(true);
        UUID subscriptionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        var prepared = new SubscriptionRefundPreparation(
                subscriptionId, attemptId, 41_400L, SubscriptionRefundProviderStatus.PREPARED);
        var started = new SubscriptionRefundPreparation(
                subscriptionId, attemptId, 41_400L, SubscriptionRefundProviderStatus.CALL_STARTED);
        var succeeded = new SubscriptionRefundPreparation(
                subscriptionId, attemptId, 41_400L, SubscriptionRefundProviderStatus.SUCCEEDED);
        Subscription review = mock(Subscription.class);
        Subscription refunded = mock(Subscription.class);
        when(transactions.prepare(eq(subscriptionId), any())).thenReturn(prepared);
        when(transactions.markProviderCallStarted(subscriptionId, attemptId)).thenReturn(started);
        when(port.refund(subscriptionId, 41_400L, attemptId)).thenReturn(RefundOutcome.SUCCEEDED);
        when(transactions.recordProviderStatus(eq(subscriptionId), eq(attemptId),
                eq(SubscriptionRefundProviderStatus.SUCCEEDED), anyString())).thenReturn(succeeded);
        when(transactions.complete(eq(subscriptionId), eq(attemptId), any()))
                .thenThrow(new IllegalStateException("db finalize failed"))
                .thenReturn(refunded);
        when(transactions.markReviewRequired(eq(subscriptionId), eq(attemptId), anyString())).thenReturn(review);
        when(transactions.reconciliation(subscriptionId)).thenReturn(succeeded);
        SubscriptionRefundApplicationService service = service(transactions, port);

        service.requestRefund(subscriptionId);
        service.reconcileRefund(subscriptionId);

        verify(port, times(1)).refund(subscriptionId, 41_400L, attemptId);
        verify(port, never()).status(any(), any());
        verify(transactions, never()).compensate(any(), any(), any());
        verify(transactions, times(2)).complete(eq(subscriptionId), eq(attemptId), any());
    }

    @Test
    void unknownProviderStatus_shouldRemainHeldWithoutSecondRefundOrCompensation() {
        SubscriptionRefundTransactionService transactions = mock(SubscriptionRefundTransactionService.class);
        SubscriptionRefundPort port = mock(SubscriptionRefundPort.class);
        when(port.enabled()).thenReturn(true);
        UUID subscriptionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        var prepared = new SubscriptionRefundPreparation(
                subscriptionId, attemptId, 41_400L, SubscriptionRefundProviderStatus.PREPARED);
        var started = new SubscriptionRefundPreparation(
                subscriptionId, attemptId, 41_400L, SubscriptionRefundProviderStatus.CALL_STARTED);
        var unknown = new SubscriptionRefundPreparation(
                subscriptionId, attemptId, 41_400L, SubscriptionRefundProviderStatus.UNKNOWN);
        Subscription review = mock(Subscription.class);
        when(transactions.prepare(eq(subscriptionId), any())).thenReturn(prepared);
        when(transactions.markProviderCallStarted(subscriptionId, attemptId)).thenReturn(started);
        when(port.refund(subscriptionId, 41_400L, attemptId)).thenReturn(RefundOutcome.UNKNOWN);
        when(port.status(subscriptionId, 41_400L, attemptId)).thenReturn(RefundOutcome.UNKNOWN);
        when(transactions.recordProviderStatus(eq(subscriptionId), eq(attemptId),
                eq(SubscriptionRefundProviderStatus.UNKNOWN), anyString())).thenReturn(unknown);
        when(transactions.markReviewRequired(eq(subscriptionId), eq(attemptId), anyString())).thenReturn(review);
        when(transactions.reconciliation(subscriptionId)).thenReturn(unknown);
        SubscriptionRefundApplicationService service = service(transactions, port);

        service.requestRefund(subscriptionId);
        service.reconcileRefund(subscriptionId);

        verify(port, times(1)).refund(subscriptionId, 41_400L, attemptId);
        verify(port, times(1)).status(subscriptionId, 41_400L, attemptId);
        verify(transactions, never()).complete(any(), any(), any());
        verify(transactions, never()).compensate(any(), any(), any());
    }

    @Test
    void permanentProviderRejectionReturnsRestoredSubscriptionWithExplicitReasonPath() {
        SubscriptionRefundTransactionService transactions = mock(SubscriptionRefundTransactionService.class);
        SubscriptionRefundPort port = mock(SubscriptionRefundPort.class);
        when(port.enabled()).thenReturn(true);
        UUID subscriptionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        var prepared = new SubscriptionRefundPreparation(
                subscriptionId, attemptId, 6_900L, SubscriptionRefundProviderStatus.PREPARED);
        var started = new SubscriptionRefundPreparation(
                subscriptionId, attemptId, 6_900L, SubscriptionRefundProviderStatus.CALL_STARTED);
        var failed = new SubscriptionRefundPreparation(
                subscriptionId, attemptId, 6_900L, SubscriptionRefundProviderStatus.FAILED);
        Subscription restored = mock(Subscription.class);
        when(transactions.prepare(eq(subscriptionId), any())).thenReturn(prepared);
        when(transactions.markProviderCallStarted(subscriptionId, attemptId)).thenReturn(started);
        when(port.refund(subscriptionId, 6_900L, attemptId)).thenReturn(RefundOutcome.FAILED);
        when(transactions.recordProviderStatus(eq(subscriptionId), eq(attemptId),
                eq(SubscriptionRefundProviderStatus.FAILED), anyString())).thenReturn(failed);
        when(transactions.compensate(eq(subscriptionId), eq(attemptId), any(), anyString()))
                .thenReturn(restored);

        Subscription result = service(transactions, port).requestRefund(subscriptionId);

        assertThat(result).isSameAs(restored);
        verify(transactions).compensate(eq(subscriptionId), eq(attemptId), any(),
                eq("SUBSCRIPTION_REFUND_PROVIDER_REJECTED"));
    }

    @Test
    void mismatchedExpectedAmountFailsBeforeProviderOrCreditMutation() {
        SubscriptionRefundTransactionService transactions = mock(SubscriptionRefundTransactionService.class);
        SubscriptionRefundPort port = mock(SubscriptionRefundPort.class);
        when(port.enabled()).thenReturn(true);
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        when(transactions.prepare(eq(userId), eq(subscriptionId), any(), eq(6900L)))
                .thenThrow(new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT));

        assertThatThrownBy(() -> service(transactions, port)
                .requestRefund(userId, subscriptionId, 6900L))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PAYMENT_STATE_CONFLICT);
        verify(port, never()).refund(any(), anyLong(), any());
        verify(port, never()).status(any(), anyLong(), any());
    }

    private SubscriptionRefundApplicationService service(
            SubscriptionRefundTransactionService transactions, SubscriptionRefundPort port) {
        Clock clock = Clock.fixed(Instant.parse("2026-07-14T01:00:00Z"), ApplicationClockConfig.SEOUL_ZONE);
        return new SubscriptionRefundApplicationService(transactions, port, clock);
    }
}
