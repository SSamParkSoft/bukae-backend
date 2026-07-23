package com.java.bukae.user.scheduler;

import com.java.bukae.user.entity.billing.BillingWebhookEvent;
import com.java.bukae.user.repository.billing.BillingWebhookEventRepository;
import com.java.bukae.user.service.billing.TossPaymentReconciliationService;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;

class TossWebhookReconciliationSchedulerTest {
    @Test
    void runtimeFailureMarksClaimedEventFailedWithoutLoggingProviderPayload() {
        BillingWebhookEventRepository repository = mock(BillingWebhookEventRepository.class);
        TossPaymentReconciliationService reconciliation = mock(TossPaymentReconciliationService.class);
        UUID eventId = UUID.randomUUID();
        BillingWebhookEvent event = BillingWebhookEvent.builder().billingWebhookEventId(eventId)
                .provider("TOSS").deduplicationKey("dedup").eventType("PAYMENT_STATUS_CHANGED")
                .payload(new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode())
                .receivedAt(LocalDateTime.now()).processingStatus("RECEIVED").build();
        when(repository.findTop50ByProcessingStatusOrderByReceivedAtAsc("RECEIVED"))
                .thenReturn(List.of(event));
        doThrow(new IllegalStateException("provider secret must not be logged"))
                .when(reconciliation).reconcile(eventId);

        new TossWebhookReconciliationScheduler(repository, reconciliation).reconcileBatch();

        verify(reconciliation).markFailed(eventId);
    }
}
