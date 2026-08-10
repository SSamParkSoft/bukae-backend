package com.java.bukae.project.workflow;

import com.java.bukae.common.constants.MdcConstants;
import com.java.bukae.common.logging.MdcScope;
import com.java.bukae.project.workflow.dto.ProjectWorkflowApproveBriefSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowPrepareReferenceTemplateSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowRequestBriefRevisionSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitPlanningMessageSignal;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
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
        try (MdcScope ignored = MdcScope.putAll(Map.of(
                MdcConstants.PROJECT_ID, request.projectId(),
                MdcConstants.USER_ID, request.userId(),
                MdcConstants.WORKFLOW_ID, workflowId,
                MdcConstants.OPERATION, "startProjectWorkflow"
        ))) {
            return startProjectWorkflowWithMdc(request, workflowId);
        }
    }

    private ProjectWorkflowStartResult startProjectWorkflowWithMdc(ProjectWorkflowStartRequest request, String workflowId) {
        WorkflowOptions options = WorkflowOptions.newBuilder()
                .setTaskQueue(properties.getProjectTaskQueue())
                .setWorkflowId(workflowId)
                .build();

        log.info(
                "Temporal project workflow 시작 요청: target={} namespace={} workflowTaskQueue={} workflow_id={} project_id={} user_id={}",
                properties.getTarget(),
                properties.getNamespace(),
                properties.getProjectTaskQueue(),
                workflowId,
                request.projectId(),
                request.userId()
        );
        ProjectWorkflow workflow = workflowClient.newWorkflowStub(ProjectWorkflow.class, options);
        try {
            WorkflowClient.start(workflow::run, request);
        } catch (WorkflowExecutionAlreadyStarted alreadyStarted) {
            log.info("Temporal project workflow 이미 시작됨: workflow_id={} project_id={}", workflowId, request.projectId());
            try {
                WorkflowExecution execution = WorkflowStub.fromTyped(workflow).getExecution();
                return ProjectWorkflowStartResult.started(
                        workflowId, execution != null ? execution.getRunId() : null);
            } catch (RuntimeException lookupFailure) {
                log.warn("Temporal project workflow 기존 run 조회 실패: workflow_id={} project_id={}",
                        workflowId, request.projectId(), lookupFailure);
                return ProjectWorkflowStartResult.started(workflowId, null);
            }
        }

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
                        "platformType", request.platformType()
                ),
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
    public void requestReferenceTemplatePreparation(ProjectWorkflowPrepareReferenceTemplateSignal request) {
        dispatchSignal(
                request.projectId(),
                "requestReferenceTemplatePreparation",
                signalWorkflow(request.projectId())::requestReferenceTemplatePreparation,
                Map.of(
                        "preparationId", request.preparationId(),
                        "benchmarkAnalysisId", request.benchmarkAnalysisId()
                ),
                request
        );
    }

    @Override
    public void requestGeneration(ProjectWorkflowCreateGenerationSignal request) {
        Map<String, Object> signalMetadata = new LinkedHashMap<>(Map.of(
                "generationRequestId", request.generationRequestId(),
                "briefVersionId", request.briefVersionId(),
                "generationMode", request.generationMode(),
                "variantCount", request.variantCount()
        ));
        if (request.payloadVersion() != null) {
            signalMetadata.put("payloadVersion", request.payloadVersion());
        }
        if (request.sourceType() != null) {
            signalMetadata.put("sourceType", request.sourceType());
        }
        if (request.outputProfile() != null) {
            signalMetadata.put("outputProfile", request.outputProfile());
        }
        dispatchSignal(
                request.projectId(),
                "requestGeneration",
                signalWorkflow(request.projectId())::requestGeneration,
                signalMetadata,
                request
        );
    }

    @Override
    public void cancelProject(UUID projectId) {
        String workflowId = properties.buildProjectWorkflowId(projectId.toString());
        try (MdcScope ignored = MdcScope.putAll(Map.of(
                MdcConstants.PROJECT_ID, projectId,
                MdcConstants.WORKFLOW_ID, workflowId,
                MdcConstants.OPERATION, "cancelProject"
        ))) {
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

        try (MdcScope ignored = MdcScope.putAll(Map.of(
                MdcConstants.PROJECT_ID, projectId,
                MdcConstants.WORKFLOW_ID, workflowId,
                MdcConstants.OPERATION, signalName
        ))) {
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
