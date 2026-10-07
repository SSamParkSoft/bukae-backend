package com.java.bukae.project.workflow;

import com.google.protobuf.util.Timestamps;
import io.temporal.api.enums.v1.TaskQueueType;
import io.temporal.api.taskqueue.v1.PollerInfo;
import io.temporal.api.workflowservice.v1.DescribeTaskQueueResponse;
import io.temporal.api.workflowservice.v1.WorkflowServiceGrpc;
import io.temporal.serviceclient.WorkflowServiceStubs;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TemporalRuntimePollerContractTest {

    @Test
    void backendActivityPollerWithinSeventyFiveSecondsIsAuthoritative() {
        WorkflowServiceStubs stubs = mock(WorkflowServiceStubs.class);
        WorkflowServiceGrpc.WorkflowServiceBlockingStub blockingStub = mock(WorkflowServiceGrpc.WorkflowServiceBlockingStub.class);
        when(stubs.blockingStub()).thenReturn(blockingStub);
        when(blockingStub.withDeadlineAfter(anyLong(), any(TimeUnit.class))).thenReturn(blockingStub);
        when(blockingStub.describeTaskQueue(any()))
                .thenReturn(pollerResponse(Instant.now().minusSeconds(5)));

        TemporalRuntimeDiagnostics diagnostics = diagnostics();

        assertThat(diagnostics.hasFreshPoller(
                stubs,
                "reference-intelligence-persistence",
                TaskQueueType.TASK_QUEUE_TYPE_ACTIVITY
        )).isTrue();
    }

    @Test
    void backendActivityPollerOlderThanSeventyFiveSecondsBlocksCapability() {
        WorkflowServiceStubs stubs = mock(WorkflowServiceStubs.class);
        WorkflowServiceGrpc.WorkflowServiceBlockingStub blockingStub = mock(WorkflowServiceGrpc.WorkflowServiceBlockingStub.class);
        when(stubs.blockingStub()).thenReturn(blockingStub);
        when(blockingStub.withDeadlineAfter(anyLong(), any(TimeUnit.class))).thenReturn(blockingStub);
        when(blockingStub.describeTaskQueue(any()))
                .thenReturn(pollerResponse(Instant.now().minusSeconds(76)));

        TemporalRuntimeDiagnostics diagnostics = diagnostics();

        assertThat(diagnostics.hasFreshPoller(
                stubs,
                "reference-intelligence-persistence",
                TaskQueueType.TASK_QUEUE_TYPE_ACTIVITY
        )).isFalse();
    }

    private DescribeTaskQueueResponse pollerResponse(Instant lastAccess) {
        return DescribeTaskQueueResponse.newBuilder()
                .addPollers(PollerInfo.newBuilder()
                        .setLastAccessTime(Timestamps.fromMillis(lastAccess.toEpochMilli()))
                        .build())
                .build();
    }

    private TemporalRuntimeDiagnostics diagnostics() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setEnabled(true);
        properties.setDispatchEnabled(true);
        properties.setReferenceV2Enabled(true);
        return new TemporalRuntimeDiagnostics(
                mock(org.springframework.context.ApplicationContext.class),
                properties,
                mock(org.springframework.beans.factory.ObjectProvider.class),
                mock(org.springframework.beans.factory.ObjectProvider.class),
                mock(org.springframework.beans.factory.ObjectProvider.class),
                mock(org.springframework.beans.factory.ObjectProvider.class),
                new ReferenceAnalysisDispatchReadiness(properties)
        );
    }
}
