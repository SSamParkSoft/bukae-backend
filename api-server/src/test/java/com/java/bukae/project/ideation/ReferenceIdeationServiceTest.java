package com.java.bukae.project.ideation;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.ReferenceAnalysisV3Fixture;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisLineageRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.service.CommonReferenceAnalysisDispatchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class ReferenceIdeationServiceTest {
    @Mock CommonReferenceAnalysisRepository commonRepository;
    @Mock CommonReferenceAnalysisLineageRepository lineageRepository;
    @Mock CommonReferenceAnalysisDispatchRepository dispatchRepository;
    @Mock ReferenceAnalysisRepository referenceRepository;
    @Mock CommonReferenceAnalysisDispatchService dispatchService;
    @Mock AccountLifecycleFence accountLifecycleFence;
    @Mock PlanAccessService planAccessService;
    private ReferenceIdeationService service;

    @BeforeEach void setUp() { service = new ReferenceIdeationService(commonRepository, lineageRepository, dispatchRepository, referenceRepository, dispatchService, new ReferenceIdeationContractValidator(), accountLifecycleFence, planAccessService); }

    @Test
    void oldThumbnailKeysRemainHiddenWhileSourceLineageAndOwnershipStayIntact() {
        UUID user = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        UUID firstRef = UUID.randomUUID(), secondRef = UUID.randomUUID();
        var analysis = com.java.bukae.project.entity.CommonReferenceAnalysis.createReferenceIdeation(user, List.of(first, second), "key");
        given(commonRepository.findByCommonAnalysisIdAndUserId(analysis.getCommonAnalysisId(), user)).willReturn(Optional.of(analysis));
        given(lineageRepository.findByIdCommonAnalysisIdOrderByIdOrdinalAsc(analysis.getCommonAnalysisId())).willReturn(List.of(
                com.java.bukae.project.entity.CommonReferenceAnalysisLineage.of(analysis.getCommonAnalysisId(), 0, first,
                        com.java.bukae.project.entity.HistoryItemType.REFERENCE, firstRef),
                com.java.bukae.project.entity.CommonReferenceAnalysisLineage.of(analysis.getCommonAnalysisId(), 1, second,
                        com.java.bukae.project.entity.HistoryItemType.REFERENCE, secondRef)));
        for (UUID refId : List.of(firstRef, secondRef)) {
            UUID source = refId.equals(firstRef) ? first : second;
            given(referenceRepository.findByReferenceAnalysisIdAndUserId(refId, user)).willReturn(Optional.of(
                    ReferenceAnalysis.builder().referenceAnalysisId(refId).userId(user).sourceId(source).platform("YOUTUBE")
                            .platformVideoId("video").sourceUrl("https://example.com/video").thumbnailStorageKey("users/old/thumbnail.jpg").build()));
        }
        var response = service.getOwned(user, analysis.getCommonAnalysisId());
        org.assertj.core.api.Assertions.assertThat(response.sources()).extracting(ReferenceIdeationResponse.Source::sourceId).containsExactly(first, second);
        org.assertj.core.api.Assertions.assertThat(response.sources()).extracting(ReferenceIdeationResponse.Source::referenceAnalysisId).containsExactly(firstRef, secondRef);
        org.assertj.core.api.Assertions.assertThat(response.sources()).extracting(ReferenceIdeationResponse.Source::sourceUrl).containsOnly("https://example.com/video");
        org.assertj.core.api.Assertions.assertThat(response.sources()).extracting(ReferenceIdeationResponse.Source::thumbnailUrl).containsOnlyNulls();
    }

    @Test
    void closedGateRejectsAdmissionBeforePersistence() {
        UUID user = UUID.randomUUID();
        CreateReferenceIdeationRequest request = new CreateReferenceIdeationRequest(List.of(
                new CreateReferenceIdeationRequest.SourceSelection(UUID.randomUUID().toString(), UUID.randomUUID().toString()),
                new CreateReferenceIdeationRequest.SourceSelection(UUID.randomUUID().toString(), UUID.randomUUID().toString())));
        assertThatThrownBy(() -> service.admit(user, request, "key"))
                .isInstanceOfSatisfying(BusinessException.class, e -> org.assertj.core.api.Assertions.assertThat(e.getErrorCode()).isEqualTo(ErrorCode.REFERENCE_IDEATION_UNAVAILABLE));
    }

    @Test
    void selectionMustMatchOwnedCompletedV3Reference() {
        ReflectionTestUtils.setField(service, "temporalEnabled", true);
        ReflectionTestUtils.setField(service, "ideationEnabled", true);
        UUID user = UUID.randomUUID(); UUID source = UUID.randomUUID(); UUID refId = UUID.randomUUID();
        given(commonRepository.findByUserIdAndIdempotencyKey(any(), any())).willReturn(Optional.empty());
        given(referenceRepository.findByReferenceAnalysisIdAndUserId(refId, user)).willReturn(Optional.empty());
        CreateReferenceIdeationRequest request = new CreateReferenceIdeationRequest(List.of(
                new CreateReferenceIdeationRequest.SourceSelection(source.toString(), refId.toString()),
                new CreateReferenceIdeationRequest.SourceSelection(UUID.randomUUID().toString(), UUID.randomUUID().toString())));
        assertThatThrownBy(() -> service.admit(user, request, "key"))
                .isInstanceOfSatisfying(BusinessException.class, e -> org.assertj.core.api.Assertions.assertThat(e.getErrorCode()).isEqualTo(ErrorCode.REFERENCE_IDEATION_NOT_FOUND));
    }

    @Test
    void idempotencyStorageEncodingKeepsTheFullPublicKeyWithinTheLegacyColumn() throws Exception {
        String raw = "k".repeat(128);
        String expected = "reference-ideation∷" + java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));

        String stored = ReflectionTestUtils.invokeMethod(service, "storedKey", raw);

        org.assertj.core.api.Assertions.assertThat(stored).isEqualTo(expected).hasSize(83);
    }
}
