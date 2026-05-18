package com.java.bukae.observability.service;

import com.java.bukae.observability.repository.AiObservabilityEventRepository;
import com.java.bukae.observability.repository.AuditEventRepository;
import com.java.bukae.observability.repository.ProductEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ObservabilityRetentionSchedulerTest {

    @Mock
    private ProductEventRepository productEventRepository;
    @Mock
    private AiObservabilityEventRepository aiObservabilityEventRepository;
    @Mock
    private AuditEventRepository auditEventRepository;

    private ObservabilityRetentionScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new ObservabilityRetentionScheduler(
                productEventRepository,
                aiObservabilityEventRepository,
                auditEventRepository
        );
    }

    @Test
    void cleanupExpiredObservabilityEvents_shouldSkipWhenDisabled() {
        ReflectionTestUtils.setField(scheduler, "retentionEnabled", false);

        scheduler.cleanupExpiredObservabilityEvents();

        verify(productEventRepository, never()).deleteAllOccurredBefore(any(LocalDateTime.class));
        verify(aiObservabilityEventRepository, never()).deleteAllOccurredBefore(any(LocalDateTime.class));
        verify(auditEventRepository, never()).deleteAllOccurredBefore(any(LocalDateTime.class));
    }

    @Test
    void cleanupExpiredObservabilityEvents_shouldDeleteByRetentionCutoffs() {
        ReflectionTestUtils.setField(scheduler, "retentionEnabled", true);
        ReflectionTestUtils.setField(scheduler, "productEventRetentionDays", 180L);
        ReflectionTestUtils.setField(scheduler, "aiEventRetentionDays", 180L);
        ReflectionTestUtils.setField(scheduler, "auditEventRetentionDays", 365L);

        scheduler.cleanupExpiredObservabilityEvents();

        verify(productEventRepository).deleteAllOccurredBefore(any(LocalDateTime.class));
        verify(aiObservabilityEventRepository).deleteAllOccurredBefore(any(LocalDateTime.class));
        verify(auditEventRepository).deleteAllOccurredBefore(any(LocalDateTime.class));
    }
}
