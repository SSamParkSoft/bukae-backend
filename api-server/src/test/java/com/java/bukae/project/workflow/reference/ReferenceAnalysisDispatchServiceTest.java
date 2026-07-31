package com.java.bukae.project.workflow.reference;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisDispatch;
import com.java.bukae.project.entity.ReferenceAnalysisDispatchStatus;
import com.java.bukae.project.repository.ReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.service.ReferenceAnalysisDispatchService;
import com.java.bukae.user.service.credit.CreditService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ReferenceAnalysisDispatchServiceTest {

    @Mock private ReferenceAnalysisDispatchRepository dispatchRepository;
    @Mock private ReferenceAnalysisRepository referenceAnalysisRepository;
    @Mock private ReferenceAnalysisTemporalGateway temporalGateway;
    @Mock private PlatformTransactionManager transactionManager;
    @Mock private CreditService creditService;
    @Spy private ObjectMapper objectMapper = new ObjectMapper();
    @InjectMocks private ReferenceAnalysisDispatchService service;

    @Test
    void admission_createsOneDeterministicProjectlessDispatchInput() {
        UUID analysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        ReferenceAnalysis analysis = ReferenceAnalysis.builder()
                .referenceAnalysisId(analysisId)
                .userId(userId)
                .sourceId(sourceId)
                .sourceUrl("https://youtu.be/video")
                .platform("YOUTUBE")
                .platformVideoId("video")
                .title("title")
                .idempotencyKey("request-1")
                .categories(Set.of())
                .build();
        given(dispatchRepository.findByReferenceAnalysisId(analysisId)).willReturn(Optional.empty());
        given(dispatchRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        ReferenceAnalysisDispatch dispatch = service.createPending(analysis);

        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.PENDING);
        assertThat(dispatch.getWorkflowId()).isEqualTo("reference-analysis:" + analysisId);
        assertThat(dispatch.getRequestHash()).hasSize(64);
        assertThat(dispatch.getWorkflowInput())
                .containsEntry("schemaVersion", "reference-analysis-pipeline.v1")
                .containsEntry("referenceAnalysisId", analysisId)
                .containsEntry("sourceId", sourceId)
                .containsEntry("userId", userId)
                .doesNotContainKey("projectId");
        verify(dispatchRepository).save(dispatch);
    }

    @Test
    void duplicateReferenceDispatch_returnsExistingRowWithoutSecondInsert() {
        ReferenceAnalysisDispatch existing = ReferenceAnalysisDispatch.pending(
                UUID.randomUUID(), UUID.randomUUID(), "key", "hash", "reference-analysis:id", Map.of());
        given(dispatchRepository.findByReferenceAnalysisId(existing.getReferenceAnalysisId()))
                .willReturn(Optional.of(existing));

        assertThat(service.createPending(ReferenceAnalysis.builder()
                .referenceAnalysisId(existing.getReferenceAnalysisId())
                .userId(existing.getUserId())
                .sourceId(UUID.randomUUID())
                .sourceUrl("https://youtu.be/video")
                .platform("YOUTUBE")
                .platformVideoId("video")
                .title("title")
                .idempotencyKey("key")
                .categories(Set.of())
                .build())).isSameAs(existing);
    }

    @Test
    void dispatchLeaseRecovery_requeuesAndDeadLettersAfterBoundedAttempts() {
        ReferenceAnalysisDispatch dispatch = ReferenceAnalysisDispatch.pending(
                UUID.randomUUID(), UUID.randomUUID(), "key", "hash", "reference-analysis:id", Map.of());
        LocalDateTime now = LocalDateTime.now();

        dispatch.markDispatching(now);
        assertThat(dispatch.isLeaseExpired(now.plusSeconds(60))).isTrue();
        dispatch.markLeaseExpired(now.plusSeconds(60));
        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.FAILED);
        assertThat(dispatch.isDispatchable(now.plusSeconds(60))).isTrue();

        for (int attempt = dispatch.getAttemptCount(); attempt < 10; attempt++) {
            dispatch.markDispatching(now.plusSeconds(61 + attempt));
            dispatch.markFailed("Temporal unavailable", now.plusSeconds(62 + attempt));
        }

        assertThat(dispatch.getAttemptCount()).isEqualTo(10);
        assertThat(dispatch.markFailed("final failure", now.plusSeconds(100))).isTrue();
        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.DEAD_LETTERED);
        assertThat(dispatch.isDispatchable(now.plusSeconds(101))).isFalse();
    }
}
