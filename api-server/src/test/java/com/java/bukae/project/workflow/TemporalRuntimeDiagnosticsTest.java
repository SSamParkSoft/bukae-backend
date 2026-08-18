package com.java.bukae.project.workflow;

import io.temporal.client.WorkflowClient;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.worker.WorkerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TemporalRuntimeDiagnosticsTest {

    @Test
    void disabledTemporalBlocksCapabilityWithoutTouchingRuntime() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setEnabled(false);
        properties.setDispatchEnabled(true);
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);
        TemporalRuntimeDiagnostics diagnostics = diagnostics(properties, readiness, null, null);

        diagnostics.refreshDispatchReadiness();

        assertThat(readiness.snapshot().code()).isEqualTo("TEMPORAL_DISABLED");
        assertThat(readiness.isDispatchEnabled()).isFalse();
    }

    @Test
    void masterGateClosedBlocksBeforeWorkerProbe() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setEnabled(true);
        properties.setDispatchEnabled(false);
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);
        TemporalRuntimeDiagnostics diagnostics = diagnostics(properties, readiness, null, null);

        diagnostics.refreshDispatchReadiness();

        assertThat(readiness.snapshot().code()).isEqualTo("DISPATCH_MASTER_GATE_DISABLED");
        assertThat(readiness.isDispatchEnabled()).isFalse();
    }

    @Test
    void missingOrStoppedBackendWorkerKeepsCapabilityBlocked() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setEnabled(true);
        properties.setDispatchEnabled(true);
        properties.setReferenceV2Enabled(true);
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);
        TemporalWorkerStartup startup = mock(TemporalWorkerStartup.class);
        when(startup.isStarted()).thenReturn(false);
        TemporalRuntimeDiagnostics diagnostics = diagnostics(properties, readiness, startup, null);

        diagnostics.refreshDispatchReadiness();

        assertThat(readiness.snapshot().code()).isEqualTo("BACKEND_WORKER_NOT_READY");
        assertThat(readiness.isDispatchEnabled()).isFalse();
    }

    private TemporalRuntimeDiagnostics diagnostics(
            TemporalWorkflowProperties properties,
            ReferenceAnalysisDispatchReadiness readiness,
            TemporalWorkerStartup startup,
            WorkflowServiceStubs stubs
    ) {
        ApplicationContext context = mock(ApplicationContext.class);
        ObjectProvider<WorkflowServiceStubs> stubsProvider = mock(ObjectProvider.class);
        ObjectProvider<WorkflowClient> clientProvider = mock(ObjectProvider.class);
        ObjectProvider<WorkerFactory> factoryProvider = mock(ObjectProvider.class);
        ObjectProvider<TemporalWorkerStartup> startupProvider = mock(ObjectProvider.class);
        when(stubsProvider.getIfAvailable()).thenReturn(stubs);
        when(startupProvider.getIfAvailable()).thenReturn(startup);
        return new TemporalRuntimeDiagnostics(
                context,
                properties,
                stubsProvider,
                clientProvider,
                factoryProvider,
                startupProvider,
                readiness
        );
    }
}
