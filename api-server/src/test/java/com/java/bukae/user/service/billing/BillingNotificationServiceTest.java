package com.java.bukae.user.service.billing;

import com.java.bukae.common.notification.SlackWebhookService;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class BillingNotificationServiceTest {
    private final SlackWebhookService slack = mock(SlackWebhookService.class);
    private final BillingNotificationService service = new BillingNotificationService(slack);
    private final UUID userId = UUID.randomUUID();
    private final UUID subscriptionId = UUID.randomUUID();
    private final UUID paymentId = UUID.randomUUID();

    @BeforeEach
    void beginTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clear();
    }

    @ParameterizedTest
    @CsvSource({"PRO_MONTHLY,월간,15900", "PRO_SIX_MONTH,6개월,59400"})
    void subscriptionPaymentWaitsForCommitAndLabelsProduct(ProductCode product, String label, long amount) {
        service.subscriptionStarted(subscription(product, amount), paymentId);
        verifyNoInteractions(slack);

        commit();

        verify(slack).sendBillingNotification(eq("구독 결제 완료 · " + label), argThat(fields ->
                fields.get("고객 ID").equals(userId.toString())
                        && fields.get("결제 ID").equals(paymentId.toString())
                        && fields.get("구독").equals(label)));
    }

    @Test
    void rollbackAndNoTransactionNeverSend() {
        service.cancellationRequested(subscription(ProductCode.PRO_MONTHLY, 15_900));
        TransactionSynchronizationManager.getSynchronizations().forEach(
                sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        TransactionSynchronizationManager.clear();

        service.cancellationRequested(subscription(ProductCode.PRO_MONTHLY, 15_900));

        verifyNoInteractions(slack);
    }

    @Test
    void cancellationSnapshotsEndDateBeforeAsyncDispatch() {
        Subscription subscription = subscription(ProductCode.PRO_MONTHLY, 15_900);
        subscription.deferRenewalUntil(LocalDateTime.of(2026, 11, 21, 12, 0));
        service.cancellationRequested(subscription);
        ReflectionTestUtils.setField(subscription, "giftDeferredUntil", LocalDateTime.of(2027, 1, 1, 0, 0));
        commit();

        verify(slack).sendBillingNotification(eq("구독 해지 신청"), argThat(fields ->
                fields.get("이용 종료일 (KST)").equals("2026-11-21 12:00")
                        && fields.get("구독 ID").equals(subscriptionId.toString())));
    }

    @Test
    void renewalFailureCarriesAttemptAndReason() {
        UUID attemptId = UUID.randomUUID();
        service.renewalFailed(subscription(ProductCode.PRO_MONTHLY, 15_900), attemptId, "REJECT_CARD_PAYMENT");
        commit();

        verify(slack).sendBillingNotification(eq("정기 결제 실패"), argThat(fields ->
                fields.get("갱신 시도 ID").equals(attemptId.toString())
                        && fields.get("실패 사유").equals("REJECT_CARD_PAYMENT")));
    }

    @Test
    void refundReportsActualRefundAmount() {
        service.refundCompleted(subscription(ProductCode.PRO_SIX_MONTH, 59_400), paymentId, 39_400);
        commit();

        verify(slack).sendBillingNotification(eq("환불 완료"), argThat(fields ->
                fields.get("환불 금액").equals("39,400원") && fields.get("구독").equals("6개월")));
    }

    @Test
    void asyncExecutorRejectionDoesNotEscapeAfterCommit() {
        doThrow(new TaskRejectedException("executor unavailable"))
                .when(slack).sendBillingNotification(anyString(), anyMap());
        service.subscriptionStarted(subscription(ProductCode.PRO_MONTHLY, 15_900), paymentId);

        assertThatCode(this::commit).doesNotThrowAnyException();
    }

    @Test
    void springTransactionRollbackSuppressesDeliveryAndCommitDelivers() {
        TransactionSynchronizationManager.clear();
        DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:billing-notice-" + UUID.randomUUID());
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        Subscription subscription = subscription(ProductCode.PRO_MONTHLY, 15_900);

        transaction.executeWithoutResult(status -> {
            service.subscriptionStarted(subscription, paymentId);
            verifyNoInteractions(slack);
            status.setRollbackOnly();
        });
        verifyNoInteractions(slack);

        transaction.executeWithoutResult(status -> {
            service.subscriptionStarted(subscription, paymentId);
            verifyNoInteractions(slack);
        });
        verify(slack).sendBillingNotification(eq("구독 결제 완료 · 월간"), anyMap());
    }

    private void commit() {
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    }

    private Subscription subscription(ProductCode product, long amount) {
        return Subscription.builder().subscriptionId(subscriptionId).userId(userId).productCode(product)
                .status(SubscriptionStatus.ACTIVE).totalPriceKrw(amount)
                .serviceEndAt(LocalDateTime.of(2026, 10, 22, 12, 0)).build();
    }
}
