package com.java.bukae.user.scheduler;

import com.java.bukae.user.repository.billing.BillingWebhookEventRepository;
import com.java.bukae.user.service.billing.TossPaymentReconciliationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class TossWebhookReconciliationScheduler {
    private final BillingWebhookEventRepository eventRepository;
    private final TossPaymentReconciliationService reconciliationService;

    @Scheduled(fixedDelayString = "${app.billing.webhook-reconciliation-interval-ms:30000}")
    public void reconcileBatch() {
        eventRepository.findTop50ByProcessingStatusOrderByReceivedAtAsc("RECEIVED")
                .forEach(event -> {
                    try {
                        reconciliationService.reconcile(event.getBillingWebhookEventId());
                    } catch (RuntimeException failure) {
                        try {
                            reconciliationService.markFailed(event.getBillingWebhookEventId());
                        } catch (RuntimeException ignored) {
                            // Keep provider payload and exception details out of logs; next operator probe can inspect the row.
                        }
                        log.warn("toss webhook reconciliation failed: eventId={}, type={}",
                                event.getBillingWebhookEventId(), event.getEventType());
                    }
                });
    }
}
