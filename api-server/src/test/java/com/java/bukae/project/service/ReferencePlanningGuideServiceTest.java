package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReferencePlanningGuideServiceTest {
    private final ReferenceIntelligenceService analyses = mock(ReferenceIntelligenceService.class);
    private final UUID owner = UUID.randomUUID();
    private final UUID id = UUID.randomUUID();

    @Test
    void readsCanonicalUtf8WithoutRecordingArtifactUse() throws Exception {
        var resource = new ClassPathResource("prompts/reference-analysis-planning-guide.v1.md");
        var service = new ReferencePlanningGuideService(analyses, resource);
        when(analyses.getIndividual(owner, id)).thenReturn(response(ReferenceAnalysisStatus.COMPLETED, true,
                Map.of("schemaVersion", "reference_analysis.v3")));
        var guide = service.getGuide(owner, id);
        assertThat(guide.version()).isEqualTo("reference-analysis-planning-guide.v1");
        assertThat(guide.instructions()).isEqualTo(resource.getContentAsString(StandardCharsets.UTF_8).stripTrailing());
        verify(analyses).getIndividual(owner, id);
        verifyNoMoreInteractions(analyses);
    }

    @Test
    void preservesOwnerLookupFailure() throws Exception {
        when(analyses.getIndividual(owner, id)).thenThrow(new BusinessException(ErrorCode.NOT_FOUND));
        assertCode(service(), ErrorCode.NOT_FOUND);
    }

    @Test
    void rejectsIncompleteBeforeCheckingPlan() throws Exception {
        when(analyses.getIndividual(owner, id)).thenReturn(response(ReferenceAnalysisStatus.QUEUED, false, null));
        assertCode(service(), ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    void rejectsUnsupportedResultBeforeCheckingPlan() throws Exception {
        when(analyses.getIndividual(owner, id)).thenReturn(response(ReferenceAnalysisStatus.COMPLETED, false,
                Map.of("schemaVersion", "reference_analysis.v2")));
        assertCode(service(), ErrorCode.REFERENCE_ANALYSIS_VERSION_UNSUPPORTED);
    }

    @Test
    void preservesUnsupportedPublicFailureInsteadOfReportingAnIncompleteJob() throws Exception {
        var unsupported = new ReferenceAnalysisResponse(ReferenceAnalysisResponse.SCHEMA_VERSION, id,
                null, null, null, null, null, null, null, ReferenceAnalysisStatus.FAILED,
                new com.java.bukae.project.dto.response.ReferenceAnalysisFailureResponse(
                        ReferenceAnalysisResponse.VERSION_UNSUPPORTED_CODE, "unsupported", false),
                null, null, null, false, false);
        when(analyses.getIndividual(owner, id)).thenReturn(unsupported);
        assertCode(service(), ErrorCode.REFERENCE_ANALYSIS_VERSION_UNSUPPORTED);
    }

    @Test
    void deniesPlanWithoutGrantingGuide() throws Exception {
        when(analyses.getIndividual(owner, id)).thenReturn(response(ReferenceAnalysisStatus.COMPLETED, false,
                Map.of("schemaVersion", "reference_analysis.v3")));
        assertCode(service(), ErrorCode.PRO_SUBSCRIPTION_REQUIRED);
    }

    private ReferencePlanningGuideService service() throws Exception {
        return new ReferencePlanningGuideService(analyses, new ByteArrayResource("지침\n".getBytes(StandardCharsets.UTF_8)));
    }

    private void assertCode(ReferencePlanningGuideService service, ErrorCode code) {
        assertThatThrownBy(() -> service.getGuide(owner, id)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }

    private ReferenceAnalysisResponse response(ReferenceAnalysisStatus status, boolean available, Map<String, Object> result) {
        return new ReferenceAnalysisResponse(ReferenceAnalysisResponse.SCHEMA_VERSION, id, null, null, null, null,
                null, null, null, status, null, result, null, null, available, available);
    }
}
