package com.java.bukae.user.service.billing;

import com.java.bukae.common.notification.SlackWebhookService;
import com.java.bukae.user.entity.subscription.Subscription;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

@Slf4j
@Service
@RequiredArgsConstructor
public class BillingNotificationService {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private final SlackWebhookService slack;

    public void subscriptionStarted(Subscription subscription, UUID paymentTransactionId) {
        afterCommit(() -> {
            Map<String, String> fields = fields(subscription);
            fields.put("결제 금액", won(subscription.getTotalPriceKrw()));
            fields.put("결제 ID", paymentTransactionId.toString());
            return new Notification("구독 결제 완료 · " + productLabel(subscription), fields);
        });
    }

    public void cancellationRequested(Subscription subscription) {
        afterCommit(() -> {
            Map<String, String> fields = fields(subscription);
            fields.put("이용 종료일 (KST)", DATE_TIME.format(subscription.effectiveServiceEndAt()));
            return new Notification("구독 해지 신청", fields);
        });
    }

    public void renewalFailed(Subscription subscription, UUID renewalAttemptId, String reason) {
        afterCommit(() -> {
            Map<String, String> fields = fields(subscription);
            fields.put("갱신 시도 ID", renewalAttemptId.toString());
            fields.put("실패 사유", reason == null || reason.isBlank() ? "확인 필요" : reason);
            return new Notification("정기 결제 실패", fields);
        });
    }

    public void refundCompleted(Subscription subscription, UUID paymentTransactionId, long amountKrw) {
        afterCommit(() -> {
            Map<String, String> fields = fields(subscription);
            fields.put("환불 금액", won(amountKrw));
            fields.put("결제 ID", paymentTransactionId.toString());
            return new Notification("환불 완료", fields);
        });
    }

    private void afterCommit(Supplier<Notification> snapshot) {
        // Billing notifications describe committed state; never send from a rolled-back or absent transaction.
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) return;
        try {
            Notification notification = snapshot.get();
            Map<String, String> details = Collections.unmodifiableMap(new LinkedHashMap<>(notification.fields()));
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        slack.sendBillingNotification(notification.title(), details);
                    } catch (RuntimeException exception) {
                        log.warn("결제 알림 예약 실패: type={}", exception.getClass().getSimpleName());
                    }
                }
            });
        } catch (RuntimeException exception) {
            log.warn("결제 알림 생성 실패: type={}", exception.getClass().getSimpleName());
        }
    }

    private Map<String, String> fields(Subscription subscription) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("고객 ID", subscription.getUserId().toString());
        fields.put("구독", productLabel(subscription));
        fields.put("구독 ID", subscription.getSubscriptionId().toString());
        return fields;
    }

    private String productLabel(Subscription subscription) {
        return switch (subscription.getProductCode()) {
            case PRO_MONTHLY -> "월간";
            case PRO_SIX_MONTH -> "6개월";
        };
    }

    private String won(long amount) {
        return NumberFormat.getIntegerInstance(Locale.KOREA).format(amount) + "원";
    }

    private record Notification(String title, Map<String, String> fields) {}
}
