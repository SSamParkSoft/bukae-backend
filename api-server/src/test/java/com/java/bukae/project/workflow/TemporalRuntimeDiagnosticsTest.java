package com.java.bukae.project.workflow;

import com.google.protobuf.util.Timestamps;
import io.temporal.api.taskqueue.v1.PollerInfo;
import io.temporal.api.workflowservice.v1.DescribeTaskQueueResponse;
import io.temporal.api.workflowservice.v1.GetSystemInfoResponse;
import io.temporal.api.workflowservice.v1.WorkflowServiceGrpc;
import io.temporal.client.WorkflowClient;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.worker.WorkerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.verify;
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

    @Test
    void workerStartedEventImmediatelyRefreshesReadiness() {
        TemporalWorkflowProperties properties = enabledProperties();
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);
        TemporalWorkerStartup startup = mock(TemporalWorkerStartup.class);
        when(startup.isStarted()).thenReturn(true);
        WorkflowServiceStubs stubs = mock(WorkflowServiceStubs.class);
        WorkflowServiceGrpc.WorkflowServiceBlockingStub blockingStub = mock(WorkflowServiceGrpc.WorkflowServiceBlockingStub.class);
        when(stubs.blockingStub()).thenReturn(blockingStub);
        when(blockingStub.withDeadlineAfter(anyLong(), any(TimeUnit.class))).thenReturn(blockingStub);
        when(blockingStub.withWaitForReady()).thenReturn(blockingStub);
        when(blockingStub.getSystemInfo(any())).thenReturn(GetSystemInfoResponse.newBuilder().build());
        when(blockingStub.describeTaskQueue(any()))
                .thenReturn(pollerResponse(Instant.now()))
                .thenReturn(pollerResponse(Instant.now()));
        TemporalRuntimeDiagnostics diagnostics = diagnostics(properties, readiness, startup, stubs);

        assertThat(readiness.snapshot().code()).isEqualTo("TEMPORAL_NOT_READY");

        diagnostics.refreshAfterWorkerStarted(new TemporalWorkerStartup.WorkerStartedEvent(startup));

        assertThat(readiness.snapshot().code()).isEqualTo("TEMPORAL_DISPATCH_READY");
        assertThat(readiness.isDispatchEnabled()).isTrue();
        verify(blockingStub).withDeadlineAfter(15L, TimeUnit.SECONDS);
        verify(blockingStub).withWaitForReady();
    }

    @Test
    void springApplicationEventDeliveryRefreshesReadinessAfterWorkerStart() {
        try (AnnotationConfigApplicationContext context =
                     new AnnotationConfigApplicationContext(SpringEventWiringTestConfiguration.class)) {
            ReferenceAnalysisDispatchReadiness readiness =
                    context.getBean(ReferenceAnalysisDispatchReadiness.class);
            TemporalRuntimeDiagnostics diagnostics = context.getBean(TemporalRuntimeDiagnostics.class);

            assertThat(readiness.snapshot().code()).isEqualTo("TEMPORAL_NOT_READY");
            assertThat(context.getBeansOfType(ApplicationListener.class).values().stream()
                    .map(listener -> (Object) listener)
                    .toList())
                    .contains(diagnostics);

            context.getBean(TemporalWorkerStartup.class).startAsync();

            assertThat(readiness.snapshot().code()).isEqualTo("TEMPORAL_DISPATCH_READY");
            assertThat(readiness.isDispatchEnabled()).isTrue();
        }
    }

    @Test
    void readinessSnapshotReportsBackendQueuePollerEvidence() {
        TemporalWorkflowProperties properties = enabledProperties();
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);
        TemporalWorkerStartup startup = mock(TemporalWorkerStartup.class);
        when(startup.isStarted()).thenReturn(true);
        WorkflowServiceStubs stubs = mock(WorkflowServiceStubs.class);
        WorkflowServiceGrpc.WorkflowServiceBlockingStub blockingStub = mock(WorkflowServiceGrpc.WorkflowServiceBlockingStub.class);
        when(stubs.blockingStub()).thenReturn(blockingStub);
        when(blockingStub.withDeadlineAfter(anyLong(), any(TimeUnit.class))).thenReturn(blockingStub);
        when(blockingStub.withWaitForReady()).thenReturn(blockingStub);
        when(blockingStub.getSystemInfo(any())).thenReturn(GetSystemInfoResponse.newBuilder().build());
        when(blockingStub.describeTaskQueue(any()))
                .thenReturn(noPollerResponse())
                .thenReturn(pollerResponse(Instant.now().minusSeconds(76)));
        TemporalRuntimeDiagnostics diagnostics = diagnostics(properties, readiness, startup, stubs);

        diagnostics.refreshDispatchReadiness();

        assertThat(readiness.snapshot().code()).isEqualTo("BACKEND_POLLER_NOT_READY");
        assertThat(readiness.snapshot().backendWorkerStarted()).isTrue();
        assertThat(readiness.snapshot().temporalGetSystemInfo())
                .isEqualTo(ReferenceAnalysisDispatchReadiness.SystemInfoStatus.PASS);
        assertThat(readiness.snapshot().queueObservations()).hasSize(2);
        assertThat(readiness.snapshot().queueObservations().get(0).observationStatus())
                .isEqualTo(ReferenceAnalysisDispatchReadiness.ObservationStatus.PASS);
        assertThat(readiness.snapshot().queueObservations().get(0).pollerSeen()).isFalse();
        assertThat(readiness.snapshot().queueObservations().get(0).latestLastAccessAt()).isNull();
        assertThat(readiness.snapshot().queueObservations().get(1).fresh()).isFalse();
        assertThat(readiness.snapshot().queueObservations().get(1).latestLastAccessAt()).isNotNull();
    }

    @ParameterizedTest
    @CsvSource({
            "60, 70, true",
            "75, 75, true",
            "76, 0, false",
            "0, 76, false",
            "-1, 0, false",
            "0, -1, false"
    })
    void bothRequiredQueuesMustHavePollersWithinSeventyFiveSeconds(
            long workflowPollAgeSeconds,
            long activityPollAgeSeconds,
            boolean expectedReady
    ) {
        Instant observedAt = Instant.parse("2026-10-07T00:00:00Z");
        TemporalWorkflowProperties properties = enabledProperties();
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);
        TemporalWorkerStartup startup = mock(TemporalWorkerStartup.class);
        when(startup.isStarted()).thenReturn(true);
        WorkflowServiceStubs stubs = mock(WorkflowServiceStubs.class);
        WorkflowServiceGrpc.WorkflowServiceBlockingStub blockingStub = mock(WorkflowServiceGrpc.WorkflowServiceBlockingStub.class);
        when(stubs.blockingStub()).thenReturn(blockingStub);
        when(blockingStub.withDeadlineAfter(anyLong(), any(TimeUnit.class))).thenReturn(blockingStub);
        when(blockingStub.withWaitForReady()).thenReturn(blockingStub);
        when(blockingStub.getSystemInfo(any())).thenReturn(GetSystemInfoResponse.newBuilder().build());
        when(blockingStub.describeTaskQueue(any()))
                .thenReturn(workflowPollAgeSeconds < 0
                        ? noPollerResponse() : pollerResponse(observedAt.minusSeconds(workflowPollAgeSeconds)))
                .thenReturn(activityPollAgeSeconds < 0
                        ? noPollerResponse() : pollerResponse(observedAt.minusSeconds(activityPollAgeSeconds)));
        TemporalRuntimeDiagnostics diagnostics = diagnostics(properties, readiness, startup, stubs);

        try (MockedStatic<Instant> clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            clock.when(Instant::now).thenReturn(observedAt);
            diagnostics.refreshDispatchReadiness();
        }

        assertThat(readiness.isDispatchEnabled()).isEqualTo(expectedReady);
        assertThat(readiness.snapshot().code()).isEqualTo(
                expectedReady ? "TEMPORAL_DISPATCH_READY" : "BACKEND_POLLER_NOT_READY");
        assertThat(readiness.snapshot().queueObservations()).hasSize(2)
                .allMatch(observation -> observation.readinessRequired()
                        && observation.cutoffAt().equals(observedAt.minusSeconds(75)));
    }

    @Test
    void queueQueryErrorIsDistinguishedAndKeepsReadinessBlocked() {
        TemporalWorkflowProperties properties = enabledProperties();
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);
        TemporalWorkerStartup startup = mock(TemporalWorkerStartup.class);
        when(startup.isStarted()).thenReturn(true);
        WorkflowServiceStubs stubs = mock(WorkflowServiceStubs.class);
        WorkflowServiceGrpc.WorkflowServiceBlockingStub blockingStub = mock(WorkflowServiceGrpc.WorkflowServiceBlockingStub.class);
        when(stubs.blockingStub()).thenReturn(blockingStub);
        when(blockingStub.withDeadlineAfter(anyLong(), any(TimeUnit.class))).thenReturn(blockingStub);
        when(blockingStub.withWaitForReady()).thenReturn(blockingStub);
        when(blockingStub.getSystemInfo(any())).thenReturn(GetSystemInfoResponse.newBuilder().build());
        when(blockingStub.describeTaskQueue(any()))
                .thenThrow(new IllegalStateException("query unavailable"));
        TemporalRuntimeDiagnostics diagnostics = diagnostics(properties, readiness, startup, stubs);

        diagnostics.refreshDispatchReadiness();

        assertThat(readiness.snapshot().code()).isEqualTo("POLL_QUERY_FAILED");
        assertThat(readiness.snapshot().queueObservations())
                .allMatch(observation -> observation.observationStatus()
                        == ReferenceAnalysisDispatchReadiness.ObservationStatus.QUERY_ERROR);
        assertThat(readiness.snapshot().queueObservations())
                .allMatch(observation -> !observation.fresh()
                        && !observation.pollerSeen()
                        && observation.latestLastAccessAt() == null
                        && observation.cutoffAt() != null);
    }

    @Test
    void temporalSystemInfoFailureIsBlockedAndQueuesAreNotAttempted() {
        TemporalWorkflowProperties properties = enabledProperties();
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);
        TemporalWorkerStartup startup = mock(TemporalWorkerStartup.class);
        when(startup.isStarted()).thenReturn(true);
        WorkflowServiceStubs stubs = mock(WorkflowServiceStubs.class);
        WorkflowServiceGrpc.WorkflowServiceBlockingStub blockingStub = mock(WorkflowServiceGrpc.WorkflowServiceBlockingStub.class);
        when(stubs.blockingStub()).thenReturn(blockingStub);
        when(blockingStub.withDeadlineAfter(anyLong(), any(TimeUnit.class))).thenReturn(blockingStub);
        when(blockingStub.withWaitForReady()).thenReturn(blockingStub);
        when(blockingStub.getSystemInfo(any())).thenThrow(new IllegalStateException("frontend unavailable"));
        TemporalRuntimeDiagnostics diagnostics = diagnostics(properties, readiness, startup, stubs);

        diagnostics.refreshDispatchReadiness();

        assertThat(readiness.snapshot().code()).isEqualTo("POLL_QUERY_FAILED");
        assertThat(readiness.snapshot().temporalGetSystemInfo())
                .isEqualTo(ReferenceAnalysisDispatchReadiness.SystemInfoStatus.BLOCKED);
        assertThat(readiness.snapshot().queueObservations())
                .allMatch(observation -> observation.observationStatus()
                        == ReferenceAnalysisDispatchReadiness.ObservationStatus.NOT_ATTEMPTED);
    }

    private TemporalWorkflowProperties enabledProperties() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setEnabled(true);
        properties.setDispatchEnabled(true);
        properties.setReferenceV2Enabled(true);
        return properties;
    }

    private DescribeTaskQueueResponse noPollerResponse() {
        return DescribeTaskQueueResponse.newBuilder().build();
    }

    private DescribeTaskQueueResponse pollerResponse(Instant lastAccess) {
        return DescribeTaskQueueResponse.newBuilder()
                .addPollers(PollerInfo.newBuilder()
                        .setLastAccessTime(Timestamps.fromMillis(lastAccess.toEpochMilli()))
                        .build())
                .build();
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

    @Configuration(proxyBeanMethods = false)
    static class SpringEventWiringTestConfiguration {

        @Bean
        TemporalWorkflowProperties temporalWorkflowProperties() {
            TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
            properties.setEnabled(true);
            properties.setDispatchEnabled(true);
            properties.setReferenceV2Enabled(true);
            return properties;
        }

        @Bean
        ReferenceAnalysisDispatchReadiness referenceAnalysisDispatchReadiness(
                TemporalWorkflowProperties properties
        ) {
            return new ReferenceAnalysisDispatchReadiness(properties);
        }

        @Bean
        WorkerFactory workerFactory() {
            return mock(WorkerFactory.class);
        }

        @Bean
        WorkflowServiceStubs workflowServiceStubs() {
            WorkflowServiceStubs stubs = mock(WorkflowServiceStubs.class);
            WorkflowServiceGrpc.WorkflowServiceBlockingStub blockingStub =
                    mock(WorkflowServiceGrpc.WorkflowServiceBlockingStub.class);
            when(stubs.blockingStub()).thenReturn(blockingStub);
            when(blockingStub.withDeadlineAfter(anyLong(), any(TimeUnit.class))).thenReturn(blockingStub);
            when(blockingStub.withWaitForReady()).thenReturn(blockingStub);
            when(blockingStub.getSystemInfo(any())).thenReturn(GetSystemInfoResponse.newBuilder().build());
            when(blockingStub.describeTaskQueue(any()))
                    .thenReturn(pollerResponse(Instant.now()))
                    .thenReturn(pollerResponse(Instant.now()))
                    .thenReturn(pollerResponse(Instant.now()));
            return stubs;
        }

        @Bean
        WorkflowClient workflowClient() {
            return mock(WorkflowClient.class);
        }

        @Bean
        TemporalWorkerStartup temporalWorkerStartup(
                WorkerFactory workerFactory,
                TemporalWorkflowProperties properties,
                ApplicationEventPublisher eventPublisher
        ) {
            return new TemporalWorkerStartup(
                    workerFactory,
                    properties,
                    new DirectExecutorService(),
                    eventPublisher
            );
        }

        @Bean
        TemporalRuntimeDiagnostics temporalRuntimeDiagnostics(
                ApplicationContext applicationContext,
                TemporalWorkflowProperties properties,
                ObjectProvider<WorkflowServiceStubs> workflowServiceStubsProvider,
                ObjectProvider<WorkflowClient> workflowClientProvider,
                ObjectProvider<WorkerFactory> workerFactoryProvider,
                ObjectProvider<TemporalWorkerStartup> temporalWorkerStartupProvider,
                ReferenceAnalysisDispatchReadiness dispatchReadiness
        ) {
            return new TemporalRuntimeDiagnostics(
                    applicationContext,
                    properties,
                    workflowServiceStubsProvider,
                    workflowClientProvider,
                    workerFactoryProvider,
                    temporalWorkerStartupProvider,
                    dispatchReadiness
            );
        }

        private static DescribeTaskQueueResponse pollerResponse(Instant lastAccess) {
            return DescribeTaskQueueResponse.newBuilder()
                    .addPollers(PollerInfo.newBuilder()
                            .setLastAccessTime(Timestamps.fromMillis(lastAccess.toEpochMilli()))
                            .build())
                    .build();
        }
    }

    private static final class DirectExecutorService extends AbstractExecutorService {

        private boolean shutdown;

        @Override
        public void shutdown() {
            shutdown = true;
        }

        @Override
        public List<Runnable> shutdownNow() {
            shutdown = true;
            return Collections.emptyList();
        }

        @Override
        public boolean isShutdown() {
            return shutdown;
        }

        @Override
        public boolean isTerminated() {
            return shutdown;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return shutdown;
        }

        @Override
        public void execute(Runnable command) {
            command.run();
        }
    }
}
