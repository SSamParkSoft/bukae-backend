package com.java.bukae.project.workflow;

import com.java.bukae.project.workflow.dto.ProjectWorkflowApproveBriefSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowRequestBriefRevisionSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSelectCategorySignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitPlanningMessageSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitReferenceSelectionSignal;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@RequiredArgsConstructor
public class TemporalWorkflowGatewayImpl implements TemporalWorkflowGateway {

    private final WorkflowClient workflowClient;
    private final TemporalWorkflowProperties properties;

    @Override
    public ProjectWorkflowStartResult startProjectWorkflow(ProjectWorkflowStartRequest request) {
        String workflowId = properties.buildProjectWorkflowId(request.projectId().toString());
        WorkflowOptions options = WorkflowOptions.newBuilder()
                .setTaskQueue(properties.getProjectTaskQueue())
                .setWorkflowId(workflowId)
                .build();

        log.info(
                "Temporal project workflow 시작 요청: target={} namespace={} workflowTaskQueue={} workflow_id={} project_id={} user_id={} test_label={}",
                properties.getTarget(),
                properties.getNamespace(),
                properties.getProjectTaskQueue(),
                workflowId,
                request.projectId(),
                request.userId(),
                request.testLabel()
        );
        ProjectWorkflow workflow = workflowClient.newWorkflowStub(ProjectWorkflow.class, options);
        WorkflowClient.start(workflow::run, request);

        WorkflowExecution execution = WorkflowStub.fromTyped(workflow).getExecution();
        String runId = execution != null ? execution.getRunId() : null;

        log.info(
                "Temporal project workflow 시작 완료: workflow_id={} run_id={} project_id={} workflowTaskQueue={} namespace={}",
                workflowId,
                runId,
                request.projectId(),
                properties.getProjectTaskQueue(),
                properties.getNamespace()
        );

        return ProjectWorkflowStartResult.started(workflowId, runId);
    }

    @Override
    public void submitBenchmark(ProjectWorkflowSubmitBenchmarkSignal request) {
        dispatchSignal(
                request.projectId(),
                "submitBenchmark",
                signalWorkflow(request.projectId())::submitBenchmark,
                Map.of(
                        "benchmarkSubmissionId", request.benchmarkSubmissionId(),
                        "platformType", request.platformType(),
                        "requestedReferencePointsCount", request.requestedReferencePoints() != null ? request.requestedReferencePoints().size() : 0
                ),
                request
        );
    }

    @Override
    public void submitReferenceSelection(ProjectWorkflowSubmitReferenceSelectionSignal request) {
        dispatchSignal(
                request.projectId(),
                "submitReferenceSelection",
                signalWorkflow(request.projectId())::submitReferenceSelection,
                Map.of(
                        "referenceSelectionId", request.referenceSelectionId(),
                        "benchmarkAnalysisId", request.benchmarkAnalysisId(),
                        "selectedDimensionsCount", request.selectedDimensions() != null ? request.selectedDimensions().size() : 0
                ),
                request
        );
    }

    @Override
    public void selectCategory(ProjectWorkflowSelectCategorySignal request) {
        dispatchSignal(
                request.projectId(),
                "selectCategory",
                signalWorkflow(request.projectId())::selectCategory,
                Map.of("category", request.category()),
                request
        );
    }

    @Override
    public void submitIntake(ProjectWorkflowSubmitIntakeSignal request) {
        dispatchSignal(
                request.projectId(),
                "submitIntake",
                signalWorkflow(request.projectId())::submitIntake,
                Map.of(
                        "intakeSubmissionId", request.intakeSubmissionId(),
                        "category", request.category(),
                        "normalizedPayloadKeys", request.normalizedPayload() != null ? request.normalizedPayload().keySet() : java.util.Set.of()
                ),
                request
        );
    }

    @Override
    public void submitPlanningMessage(ProjectWorkflowSubmitPlanningMessageSignal request) {
        dispatchSignal(
                request.projectId(),
                "submitPlanningMessage",
                signalWorkflow(request.projectId())::submitPlanningMessage,
                Map.of(
                        "planningSessionId", request.planningSessionId(),
                        "messageType", request.messageType(),
                        "messageLength", request.message() != null ? request.message().length() : 0,
                        "payloadKeys", request.payload() != null ? request.payload().keySet() : Set.of()
                ),
                request
        );
    }

    @Override
    public void approveBrief(ProjectWorkflowApproveBriefSignal request) {
        dispatchSignal(
                request.projectId(),
                "approveBrief",
                signalWorkflow(request.projectId())::approveBrief,
                Map.of(
                        "briefVersionId", request.briefVersionId(),
                        "approvedByUserId", request.approvedByUserId()
                ),
                request
        );
    }

    @Override
    public void requestBriefRevision(ProjectWorkflowRequestBriefRevisionSignal request) {
        dispatchSignal(
                request.projectId(),
                "requestBriefRevision",
                signalWorkflow(request.projectId())::requestBriefRevision,
                Map.of(
                        "briefVersionId", request.briefVersionId(),
                        "revisionNoteLength", request.revisionNote() != null ? request.revisionNote().length() : 0
                ),
                request
        );
    }

    @Override
    public void requestGeneration(ProjectWorkflowCreateGenerationSignal request) {
        dispatchSignal(
                request.projectId(),
                "requestGeneration",
                signalWorkflow(request.projectId())::requestGeneration,
                Map.of(
                        "generationRequestId", request.generationRequestId(),
                        "briefVersionId", request.briefVersionId(),
                        "generationMode", request.generationMode(),
                        "variantCount", request.variantCount()
                ),
                request
        );
    }

    @Override
    public void cancelProject(UUID projectId) {
        String workflowId = properties.buildProjectWorkflowId(projectId.toString());
        try {
            ProjectWorkflow workflow = workflowClient.newWorkflowStub(ProjectWorkflow.class, workflowId);
            WorkflowStub.fromTyped(workflow).cancel();
            log.info("Temporal project workflow 취소 요청: workflow_id={}, project_id={}", workflowId, projectId);
        } catch (RuntimeException exception) {
            log.warn("Temporal project workflow 취소 요청 실패: workflow_id={}, project_id={}", workflowId, projectId, exception);
        }
    }

    private ProjectWorkflow signalWorkflow(UUID projectId) {
        String workflowId = properties.buildProjectWorkflowId(projectId.toString());
        log.info(
                "Temporal workflow stub 생성: workflow_id={} project_id={} namespace={} workflowTaskQueue={} persistenceTaskQueue={}",
                workflowId,
                projectId,
                properties.getNamespace(),
                properties.getProjectTaskQueue(),
                properties.getProjectPersistenceTaskQueue()
        );
        return workflowClient.newWorkflowStub(ProjectWorkflow.class, workflowId);
    }

    private <T> void dispatchSignal(UUID projectId, String signalName, SignalInvoker<T> invoker, Map<String, Object> details, T request) {
        String workflowId = properties.buildProjectWorkflowId(projectId.toString());
        Map<String, Object> signalDetails = new LinkedHashMap<>();
        signalDetails.put("workflowId", workflowId);
        signalDetails.put("projectId", projectId);
        signalDetails.put("signalName", signalName);
        signalDetails.put("namespace", properties.getNamespace());
        signalDetails.put("workflowTaskQueue", properties.getProjectTaskQueue());
        signalDetails.put("persistenceTaskQueue", properties.getProjectPersistenceTaskQueue());
        signalDetails.putAll(details);

        try {
            log.info("Temporal workflow signal dispatch 시도: {}", signalDetails);
            invoker.invoke(request);
            log.info("Temporal workflow signal dispatch 완료: {}", signalDetails);
        } catch (RuntimeException exception) {
            Throwable rootCause = rootCauseOf(exception);
            log.warn(
                    "Temporal workflow signal dispatch 실패: {} rootCauseType={} rootCauseMessage={}",
                    signalDetails,
                    rootCause.getClass().getName(),
                    rootCause.getMessage(),
                    exception
            );
            throw exception;
        }
    }

    private Throwable rootCauseOf(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    @FunctionalInterface
    private interface SignalInvoker<T> {
        void invoke(T request);
    }
}
