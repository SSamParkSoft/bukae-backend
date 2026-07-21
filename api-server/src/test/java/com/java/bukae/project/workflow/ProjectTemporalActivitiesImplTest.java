package com.java.bukae.project.workflow;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.java.bukae.project.dto.internal.request.ProjectFailureRecordRequest;
import com.java.bukae.project.dto.internal.response.ProjectFailureRecordResponse;
import com.java.bukae.project.runtime.ProjectRuntimeInternalService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProjectTemporalActivitiesImplTest {

    @Mock
    private ProjectRuntimeInternalService projectRuntimeInternalService;

    @Test
    void recordProjectFailure_shouldUnwrapNestedTemporalPayload() {
        ProjectTemporalActivitiesImpl activities = new ProjectTemporalActivitiesImpl(
                projectRuntimeInternalService,
                JsonMapper.builder().build()
        );
        UUID projectId = UUID.randomUUID();
        UUID benchmarkSubmissionId = UUID.randomUUID();
        Map<String, Object> failurePayload = new LinkedHashMap<>();
        failurePayload.put("signalName", "submitIntake");
        failurePayload.put("operationName", "handle_intake_submission");
        failurePayload.put("failureStage", "PLANNING");
        failurePayload.put("failureCategory", "planning_pt1_failed");
        failurePayload.put("failureSummary", "PT1 질문 생성에 실패했습니다.");
        failurePayload.put("retryable", true);
        failurePayload.put("suggestedAction", "다시 시도해 주세요.");
        failurePayload.put("source", "benchmark");
        failurePayload.put("benchmarkSubmissionId", benchmarkSubmissionId.toString());
        failurePayload.put("occurredAt", "2026-05-18T22:28:57.113+09:00");
        failurePayload.put("errorCode", "planning_pt1_failed");
        failurePayload.put("errorMessage", "provider failed");

        Map<String, Object> request = Map.of(
                "projectId", projectId.toString(),
                "payload", Map.of("payload", failurePayload)
        );

        org.mockito.Mockito.when(projectRuntimeInternalService.recordProjectFailure(
                eq(projectId), org.mockito.ArgumentMatchers.any(ProjectFailureRecordRequest.class)))
                .thenReturn(new ProjectFailureRecordResponse(
                        "APPLIED",
                        projectId,
                        benchmarkSubmissionId,
                        "FAILED",
                        "FAILED",
                        "RELEASED",
                        400L
                ));

        Map<String, Object> response = activities.recordProjectFailure(request);

        ArgumentCaptor<ProjectFailureRecordRequest> captor =
                ArgumentCaptor.forClass(ProjectFailureRecordRequest.class);
        verify(projectRuntimeInternalService).recordProjectFailure(eq(projectId), captor.capture());
        assertThat(captor.getValue().failureCategory()).isEqualTo("planning_pt1_failed");
        assertThat(captor.getValue().source()).isEqualTo("benchmark");
        assertThat(captor.getValue().benchmarkSubmissionId()).isEqualTo(benchmarkSubmissionId);
        assertThat(captor.getValue().occurredAt()).isEqualTo("2026-05-18T22:28:57.113+09:00");
        assertThat(response)
                .containsEntry("status", "APPLIED")
                .containsEntry("benchmarkSubmissionId", benchmarkSubmissionId.toString())
                .containsEntry("creditStatus", "RELEASED")
                .containsEntry("releasedAmount", 400L);
    }
}
