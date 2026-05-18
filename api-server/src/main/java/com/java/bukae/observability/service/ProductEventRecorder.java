package com.java.bukae.observability.service;

import com.java.bukae.common.constants.MdcConstants;
import com.java.bukae.observability.entity.ProductEvent;
import com.java.bukae.observability.repository.ProductEventRepository;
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
public class ProductEventRecorder {

    private final ProductEventRepository productEventRepository;
    private final TelemetryPayloadSanitizer payloadSanitizer;
    private final TransactionTemplate transactionTemplate;

    public ProductEventRecorder(
            ProductEventRepository productEventRepository,
            TelemetryPayloadSanitizer payloadSanitizer,
            PlatformTransactionManager transactionManager
    ) {
        this.productEventRepository = productEventRepository;
        this.payloadSanitizer = payloadSanitizer;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void recordProjectEvent(
            String eventName,
            UUID userId,
            UUID projectId,
            String workflowStep,
            String category,
            Map<String, Object> properties
    ) {
        try {
            transactionTemplate.executeWithoutResult(status -> productEventRepository.save(ProductEvent.create(
                    eventName,
                    userId,
                    projectId,
                    "server",
                    workflowStep,
                    category,
                    payloadSanitizer.sanitize(properties),
                    MDC.get(MdcConstants.TRACE_ID)
            )));
        } catch (RuntimeException exception) {
            log.warn("product event 저장 실패: event_name={} project_id={} type={}",
                    eventName, projectId, exception.getClass().getSimpleName());
        }
    }
}
