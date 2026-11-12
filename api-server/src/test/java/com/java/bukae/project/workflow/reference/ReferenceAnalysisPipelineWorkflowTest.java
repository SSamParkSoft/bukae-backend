package com.java.bukae.project.workflow.reference;

import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import io.temporal.activity.ActivityMethod;
import io.temporal.workflow.WorkflowMethod;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReferenceAnalysisPipelineWorkflowTest {

    @Test
    void storedFailureCodesFitExistingColumn() {
        assertThat(ReferenceFailure.values()).allSatisfy(failure ->
                assertThat(failure.name().length()).isLessThanOrEqualTo(40));
    }

    @Test
    void workflowContract_usesDeterministicProjectlessIdentityAndVersionedResult() throws Exception {
        Method workflowMethod = ReferenceAnalysisPipelineWorkflow.class
                .getDeclaredMethod("run", ReferenceAnalysisPipelineRequest.class);
        WorkflowMethod annotation = workflowMethod.getAnnotation(WorkflowMethod.class);
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("originalUrl", "https://youtu.be/short");
        source.put("platform", "YOUTUBE");
        source.put("platformVideoId", "short");
        source.put("title", "reference");
        source.put("memo", null);
        source.put("categoryIds", java.util.List.of());

        ReferenceAnalysisPipelineRequest request = new ReferenceAnalysisPipelineRequest(
                ReferenceIntelligenceTemporalContract.WORKFLOW_INPUT_VERSION,
                com.java.bukae.project.entity.ReferenceAnalysis.CONTRACT_VERSION_V3,
                referenceAnalysisId,
                sourceId,
                userId,
                source,
                "request-hash",
                ReferenceIntelligenceTemporalContract.WORKFLOW_ID_PREFIX + referenceAnalysisId);

        assertThat(annotation).isNotNull();
        assertThat(annotation.name()).isEqualTo(ReferenceIntelligenceTemporalContract.INDIVIDUAL_WORKFLOW);
        assertThat(request.workflowId()).isEqualTo("reference-analysis:" + referenceAnalysisId);
        assertThat(request.source()).doesNotContainKey("projectId");
        assertThat(ReferenceAnalysisPipelineWorkflowImpl.class)
                .isAssignableTo(ReferenceAnalysisPipelineWorkflow.class);

        ReferenceAnalysisPipelineResult result = new ReferenceAnalysisPipelineResult(
                ReferenceIntelligenceTemporalContract.WORKFLOW_RESULT_VERSION,
                referenceAnalysisId,
                sourceId,
                ReferenceAnalysisStatus.COMPLETED,
                UUID.randomUUID(),
                null);
        assertThat(result.status()).isEqualTo(ReferenceAnalysisStatus.COMPLETED);
        assertThat(result.failure()).isNull();
    }

    @Test
    void workflowAndActivityPayloadVersions_rejectUnknownVersions() {
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        assertThatThrownBy(() -> new ReferenceAnalysisPipelineRequest(
                "reference-analysis.v0", com.java.bukae.project.entity.ReferenceAnalysis.CONTRACT_VERSION_V3,
                referenceAnalysisId, sourceId, userId,
                Map.of("originalUrl", "https://youtu.be/short"), "hash", "reference-analysis:" + referenceAnalysisId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(ReferenceIntelligenceTemporalContract.WORKFLOW_INPUT_VERSION);
        assertThatThrownBy(() -> new ReferenceAnalysisPipelineResult(
                "reference-analysis.v0", referenceAnalysisId, sourceId,
                ReferenceAnalysisStatus.FAILED, null, ReferenceFailure.INTERNAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(ReferenceIntelligenceTemporalContract.WORKFLOW_RESULT_VERSION);
    }

    @Test
    void activityContract_registersExactNamesOnThePersistenceBoundary() throws Exception {
        Map<String, String> names = new LinkedHashMap<>();
        for (Method method : ReferenceAnalysisTemporalActivities.class.getDeclaredMethods()) {
            ActivityMethod annotation = method.getAnnotation(ActivityMethod.class);
            assertThat(annotation).as(method.getName()).isNotNull();
            names.put(method.getName(), annotation.name());
        }

        assertThat(names).containsEntry(
                "markReferenceAnalysisMetadataPending",
                ReferenceIntelligenceTemporalContract.MARK_METADATA_PENDING);
        assertThat(names).containsEntry(
                "authorizeReferenceAnalysis",
                ReferenceIntelligenceTemporalContract.AUTHORIZE_REFERENCE_ANALYSIS);
        assertThat(names).containsEntry(
                "persistReferenceAnalysisResult",
                ReferenceIntelligenceTemporalContract.PERSIST_REFERENCE_ANALYSIS_RESULT);
        assertThat(names).containsEntry(
                "recordReferenceAnalysisFailure",
                ReferenceIntelligenceTemporalContract.RECORD_REFERENCE_ANALYSIS_FAILURE);
        assertThat(ReferenceIntelligenceTemporalContract.WORKFLOW_TASK_QUEUE)
                .isEqualTo("reference-intelligence-lifecycle");
        assertThat(ReferenceIntelligenceTemporalContract.BACKEND_PERSISTENCE_TASK_QUEUE)
                .isEqualTo("reference-intelligence-persistence");
        assertThat(ReferenceIntelligenceTemporalContract.AI_ANALYSIS_TASK_QUEUE)
                .isEqualTo("reference-intelligence-analysis");
    }
}
