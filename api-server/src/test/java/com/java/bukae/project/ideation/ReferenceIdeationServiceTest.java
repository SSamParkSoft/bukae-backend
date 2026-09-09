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
import com.java.bukae.project.service.ReferenceThumbnailStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditService;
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
    @Mock ReferenceThumbnailStorageService thumbnailStorageService;
    @Mock AccountLifecycleFence accountLifecycleFence;
    @Mock CreditService creditService;
    @Mock CreditCostPolicy creditCostPolicy;
    @Mock CreditEventRepository creditEventRepository;
    private ReferenceIdeationService service;

    @BeforeEach void setUp() { service = new ReferenceIdeationService(commonRepository, lineageRepository, dispatchRepository, referenceRepository, dispatchService, thumbnailStorageService, new ReferenceIdeationContractValidator(), accountLifecycleFence, creditService, creditCostPolicy, creditEventRepository); }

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
