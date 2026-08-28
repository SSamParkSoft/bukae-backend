package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.CommonHistorySelection;
import com.java.bukae.project.dto.request.CreateCommonHistoryRequest;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.ReferenceAnalysisV3Fixture;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisLineageRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.user.repository.account.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class CommonReferenceAnalysisServiceTest {

    @Mock private CommonReferenceAnalysisRepository commonRepository;
    @Mock private CommonReferenceAnalysisLineageRepository lineageRepository;
    @Mock private CommonReferenceAnalysisDispatchRepository dispatchRepository;
    @Mock private ReferenceAnalysisRepository referenceRepository;
    @Mock private ProjectRepository projectRepository;
    @Mock private BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    @Mock private BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    @Mock private ReferenceHistoryLeafNormalizer leafNormalizer;
    @Mock private CommonReferenceThumbnailAssembler thumbnailAssembler;
    @Mock private CommonReferenceAnalysisDispatchService dispatchService;
    @Mock private UserRepository userRepository;

    private CommonReferenceAnalysisService service;

    @BeforeEach
    void setUp() {
        service = new CommonReferenceAnalysisService(
                commonRepository, lineageRepository, dispatchRepository, referenceRepository, projectRepository,
                benchmarkAnalysisRepository, benchmarkSubmissionRepository, leafNormalizer, thumbnailAssembler,
                dispatchService, userRepository);
        lenient().when(userRepository.findById(any())).thenReturn(Optional.empty());
    }

    @Test
    void admitReturnsTheSingleAuthoritativeResponseEnvelope() {
        UUID userId = UUID.randomUUID();
        UUID referenceId1 = UUID.randomUUID();
        UUID referenceId2 = UUID.randomUUID();
        given(thumbnailAssembler.assemble(any(), any(), any(), any())).willReturn(List.of());
        ReferenceAnalysis first = completed(userId, UUID.randomUUID());
        ReferenceAnalysis second = completed(userId, UUID.randomUUID());
        given(referenceRepository.findByReferenceAnalysisIdAndUserId(referenceId1, userId)).willReturn(Optional.of(first));
        given(referenceRepository.findByReferenceAnalysisIdAndUserId(referenceId2, userId)).willReturn(Optional.of(second));
        given(referenceRepository.findBySourceIdAndUserId(first.getSourceId(), userId)).willReturn(Optional.of(first));
        given(referenceRepository.findBySourceIdAndUserId(second.getSourceId(), userId)).willReturn(Optional.of(second));
        given(commonRepository.save(any())).willAnswer(invocation -> {
            CommonReferenceAnalysis saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "commonAnalysisId", UUID.randomUUID());
            return saved;
        });

        CommonReferenceAnalysisResponse response = service.admit(userId,
                new CreateCommonHistoryRequest(List.of(
                        new CommonHistorySelection("REFERENCE", referenceId1),
                        new CommonHistorySelection("REFERENCE", referenceId2)), null), "common-key");

        assertThat(response.schemaVersion()).isEqualTo("reference-common-response.v3");
        assertThat(response.status()).hasToString("QUEUED");
        assertThat(response.sourceIds()).containsExactly(first.getSourceId(), second.getSourceId());
        assertThat(response.result()).isNull();
        assertThat(response.thumbnailMosaic()).isEmpty();
    }

    @Test
    void betaRejectsSelectionCardinalityWithFrozenError() {
        UUID userId = UUID.randomUUID();
        assertThatThrownBy(() -> service.admit(userId,
                new CreateCommonHistoryRequest(List.of(new CommonHistorySelection("REFERENCE", UUID.randomUUID())), null), "key"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COMMON_SELECTION_CARDINALITY));
    }

    @Test
    void missingIdempotencyKeyUsesFrozenError() {
        assertThatThrownBy(() -> service.admit(UUID.randomUUID(),
                new CreateCommonHistoryRequest(List.of(), null), null))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COMMON_IDEMPOTENCY_KEY_REQUIRED));
    }

    private ReferenceAnalysis completed(UUID userId, UUID sourceId) {
        ReferenceAnalysis result = ReferenceAnalysis.create(
                userId, sourceId, "https://youtu.be/video", "YOUTUBE", "video", "title", null, UUID.randomUUID().toString(), Set.of());
        result.authorizeMetadata(120, List.of());
        result.markPersisting();
        Map<String, Object> payload = ReferenceAnalysisV3Fixture.result(new java.math.BigDecimal("120"));
        Map<String, Object> evidence = (Map<String, Object>) ((List<?>) ((Map<?, ?>) ((List<?>) payload.get("frameworkStages")).getFirst())
                .get("videoEvidence")).getFirst();
        ReflectionTestUtils.setField(result, "referenceAnalysisId", UUID.fromString(String.valueOf(evidence.get("referenceAnalysisId"))));
        result.complete(payload);
        return result;
    }
}
