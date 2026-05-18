package com.java.bukae.observability.service;

import com.java.bukae.observability.repository.AiObservabilityEventRepository;
import com.java.bukae.observability.repository.AuditEventRepository;
import com.java.bukae.observability.repository.ProductEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Slf4j
@Component
@RequiredArgsConstructor
public class ObservabilityRetentionScheduler {

    private final ProductEventRepository productEventRepository;
    private final AiObservabilityEventRepository aiObservabilityEventRepository;
    private final AuditEventRepository auditEventRepository;

    @Value("${app.observability.retention.enabled:true}")
    private boolean retentionEnabled;

    @Value("${app.observability.retention.product-event-days:180}")
    private long productEventRetentionDays;

    @Value("${app.observability.retention.ai-event-days:180}")
    private long aiEventRetentionDays;

    @Value("${app.observability.retention.audit-event-days:365}")
    private long auditEventRetentionDays;

    @Transactional
    @Scheduled(cron = "${app.observability.retention.cron:0 30 3 * * *}")
    public void cleanupExpiredObservabilityEvents() {
        if (!retentionEnabled) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        int deletedProductEvents = productEventRepository.deleteAllOccurredBefore(
                now.minusDays(Math.max(1, productEventRetentionDays)));
        int deletedAiEvents = aiObservabilityEventRepository.deleteAllOccurredBefore(
                now.minusDays(Math.max(1, aiEventRetentionDays)));
        int deletedAuditEvents = auditEventRepository.deleteAllOccurredBefore(
                now.minusDays(Math.max(1, auditEventRetentionDays)));

        if (deletedProductEvents > 0 || deletedAiEvents > 0 || deletedAuditEvents > 0) {
            log.info("observability retention cleanup 완료: product_events={} ai_events={} audit_events={}",
                    deletedProductEvents, deletedAiEvents, deletedAuditEvents);
        }
    }
}
