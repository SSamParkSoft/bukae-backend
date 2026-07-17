package com.java.bukae.observability.service;

import com.java.bukae.common.constants.MdcConstants;
import com.java.bukae.observability.entity.AuditEvent;
import com.java.bukae.observability.repository.AuditEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
public class AuditEventRecorder {

    private final AuditEventRepository auditEventRepository;
    private final TelemetryPayloadSanitizer payloadSanitizer;
    private final TelemetryOwnerGuard ownerGuard;
    private final TransactionTemplate transactionTemplate;

    public AuditEventRecorder(
            AuditEventRepository auditEventRepository,
            TelemetryPayloadSanitizer payloadSanitizer,
            TelemetryOwnerGuard ownerGuard,
            PlatformTransactionManager transactionManager
    ) {
        this.auditEventRepository = auditEventRepository;
        this.payloadSanitizer = payloadSanitizer;
        this.ownerGuard = ownerGuard;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void record(
            String eventName,
            UUID actorUserId,
            String actorRole,
            UUID targetUserId,
            UUID projectId,
            String outcome,
            String reasonCode,
            Map<String, Object> properties
    ) {
        try {
            transactionTemplate.executeWithoutResult(status -> {
                ownerGuard.verifyAudit(actorUserId, targetUserId, projectId);
                auditEventRepository.save(AuditEvent.create(
                    eventName,
                    actorUserId,
                    actorRole,
                    targetUserId,
                    projectId,
                    MDC.get(MdcConstants.TRACE_ID),
                    outcome,
                    reasonCode,
                    payloadSanitizer.sanitize(properties)
                ));
            });
        } catch (RuntimeException exception) {
            log.warn("audit event 저장 실패: event_name={} project_id={} type={}",
                    eventName, projectId, exception.getClass().getSimpleName());
        }
    }
}
