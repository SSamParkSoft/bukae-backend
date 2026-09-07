package com.java.bukae.project.workflow.common;

import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowStub;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.workflow.Workflow;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CommonReferenceAnalysisTemporalGatewayTest {
    @Test
    @SuppressWarnings("unchecked")
    void duplicateStartRecoversTheExistingRunIdentity() {
        try (TestWorkflowEnvironment environment = TestWorkflowEnvironment.newInstance()) {
            environment.newWorker(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE)
                    .registerWorkflowImplementationTypes(PendingWorkflow.class);
            environment.start();
            ObjectProvider<WorkflowClient> provider = mock(ObjectProvider.class);
            when(provider.getIfAvailable()).thenReturn(environment.getWorkflowClient());
            CommonReferenceAnalysisTemporalGateway gateway = new CommonReferenceAnalysisTemporalGateway(provider);

            Map<String, Object> request = Map.of("contractVersion", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1);
            ProjectWorkflowStartResult first = gateway.startWorkflow(request, "ideation-duplicate-start");
            ProjectWorkflowStartResult retry = gateway.startWorkflow(request, "ideation-duplicate-start");

            assertThat(first.runId()).isNotBlank();
            assertThat(retry).isEqualTo(first);
        }
    }

    @Test
    void legacyContractIsRejectedBeforeTemporalStart() {
        ObjectProvider<WorkflowClient> provider = mock(ObjectProvider.class);
        CommonReferenceAnalysisTemporalGateway gateway = new CommonReferenceAnalysisTemporalGateway(provider);

        assertThatThrownBy(() -> gateway.startWorkflow(Map.of(), "legacy-direct-start"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("legacy common reference workflow is retired");
        assertThatThrownBy(() -> gateway.startWorkflow(
                Map.of("contractVersion", "reference-common.v3"), "legacy-v3-start"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> gateway.startWorkflow(null, "legacy-null-start"))
                .isInstanceOf(IllegalArgumentException.class);
        org.mockito.Mockito.verifyNoInteractions(provider);
    }

    @Test
    @SuppressWarnings("unchecked")
    void unavailableClientDoesNotAcknowledgeDispatch() {
        ObjectProvider<WorkflowClient> provider = mock(ObjectProvider.class);
        CommonReferenceAnalysisTemporalGateway gateway = new CommonReferenceAnalysisTemporalGateway(provider);
        assertThatThrownBy(() -> gateway.startWorkflow(
                Map.of("contractVersion", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1), "ideation-unavailable"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void ideationCompletedBeforeDispatchAcknowledgmentCannotStartAnotherRun() {
        try (TestWorkflowEnvironment environment = TestWorkflowEnvironment.newInstance()) {
            environment.newWorker(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE)
                    .registerWorkflowImplementationTypes(CompletedWorkflow.class);
            environment.start();
            ObjectProvider<WorkflowClient> provider = mock(ObjectProvider.class);
            WorkflowClient client = environment.getWorkflowClient();
            when(provider.getIfAvailable()).thenReturn(client);
            CommonReferenceAnalysisTemporalGateway gateway = new CommonReferenceAnalysisTemporalGateway(provider);
            Map<String, Object> request = Map.of("contractVersion", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1);
            String workflowId = "ideation-completed-before-ack";

            ProjectWorkflowStartResult first = gateway.startWorkflow(request, workflowId);
            WorkflowStub execution = client.newUntypedWorkflowStub(workflowId);
            assertThat(execution.getResult(Map.class)).containsEntry("done", true);
            ProjectWorkflowStartResult retry = gateway.startWorkflow(request, workflowId);

            assertThat(retry).isEqualTo(first);
        }
    }

    public static class PendingWorkflow implements CommonReferenceAnalysisWorkflow {
        @Override
        public Map<String, Object> run(Map<String, Object> request) {
            Workflow.await(() -> false);
            return Map.of();
        }
    }

    public static class CompletedWorkflow implements CommonReferenceAnalysisWorkflow {
        @Override
        public Map<String, Object> run(Map<String, Object> request) {
            return Map.of("done", true);
        }
    }
}
