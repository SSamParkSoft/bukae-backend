package com.java.bukae.observability.service;

import com.java.bukae.observability.dto.AiObservabilityEventIngestRequest;
import com.java.bukae.observability.repository.AiObservabilityEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class AiObservabilityEventRecorderTest {

    @Mock
    private AiObservabilityEventRepository aiObservabilityEventRepository;

    @Mock
    private TelemetryOwnerGuard ownerGuard;

    private AiObservabilityEventRecorder recorder;

    @BeforeEach
    void setUp() {
        recorder = new AiObservabilityEventRecorder(
                aiObservabilityEventRepository,
                new TelemetryPayloadSanitizer(),
                ownerGuard,
                new ImmediateTransactionManager()
        );
    }

    @Test
    void record_shouldTreatConcurrentUniqueConflictAsDuplicate() {
        given(aiObservabilityEventRepository.existsByIdempotencyKey("ai-event:test"))
                .willReturn(false, true);
        given(aiObservabilityEventRepository.saveAndFlush(any()))
                .willThrow(new DataIntegrityViolationException("duplicate"));

        boolean created = recorder.record(sampleRequest("ai-event:test"));

        assertThat(created).isFalse();
    }

    private AiObservabilityEventIngestRequest sampleRequest(String idempotencyKey) {
        return new AiObservabilityEventIngestRequest(
                idempotencyKey,
                "llm:call_complete",
                UUID.randomUUID(),
                UUID.randomUUID(),
                "workflow",
                "run",
                "handle_generation_request",
                1,
                "generation",
                "generation_filming_guide_prompt",
                "v1",
                "gemini-3.1-flash-lite",
                "quality",
                100,
                50,
                10,
                7,
                167,
                90,
                50,
                BigDecimal.valueOf(0.001),
                1234L,
                "STOP",
                "passed",
                null,
                null,
                null,
                null,
                null,
                Map.of("root_keys", "scenes")
        );
    }

    private static class ImmediateTransactionManager implements PlatformTransactionManager {
        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
        }

        @Override
        public void rollback(TransactionStatus status) {
        }
    }
}
