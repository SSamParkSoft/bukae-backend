package com.java.bukae.project.workflow;

import io.temporal.api.enums.v1.TaskQueueType;
import io.temporal.api.taskqueue.v1.PollerInfo;
import io.temporal.api.taskqueue.v1.TaskQueue;
import io.temporal.api.workflowservice.v1.DescribeTaskQueueRequest;
import io.temporal.api.workflowservice.v1.GetSystemInfoRequest;
import io.temporal.client.WorkflowClient;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.worker.WorkerFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@RequiredArgsConstructor
public class TemporalRuntimeDiagnostics implements ApplicationListener<TemporalWorkerStartup.WorkerStartedEvent> {

    static final long POLLER_FRESHNESS_SECONDS = 30L;

    private final ApplicationContext applicationContext;
    private final TemporalWorkflowProperties properties;
    private final ObjectProvider<WorkflowServiceStubs> workflowServiceStubsProvider;
    private final ObjectProvider<WorkflowClient> workflowClientProvider;
    private final ObjectProvider<WorkerFactory> workerFactoryProvider;
    private final ObjectProvider<TemporalWorkerStartup> temporalWorkerStartupProvider;
    private final ReferenceAnalysisDispatchReadiness dispatchReadiness;

    @EventListener(ApplicationReadyEvent.class)
    public void logRuntimeState() {
        log.info(
                "Temporal runtime 진단: enabled={} target={} namespace={} workflowTaskQueue={} persistenceTaskQueue={} retryDelayMs={}",
                properties.isEnabled(),
                properties.getTarget(),
                properties.getNamespace(),
                properties.getProjectTaskQueue(),
                properties.getProjectPersistenceTaskQueue(),
                properties.getWorkerStartRetryDelayMs()
        );

        if (!properties.isEnabled()) {
            log.warn("Temporal runtime 비활성화 상태입니다. APP_TEMPORAL_ENABLED 값을 확인하세요.");
            return;
        }

        boolean hasServiceStubs = workflowServiceStubsProvider.getIfAvailable() != null;
        boolean hasWorkflowClient = workflowClientProvider.getIfAvailable() != null;
        boolean hasWorkerFactory = workerFactoryProvider.getIfAvailable() != null;
        boolean hasWorkerStartup = temporalWorkerStartupProvider.getIfAvailable() != null;

        log.info(
                "Temporal runtime bean 상태: serviceStubs={} workflowClient={} workerFactory={} workerStartup={}",
                hasServiceStubs,
                hasWorkflowClient,
                hasWorkerFactory,
                hasWorkerStartup
        );

        if (hasWorkerFactory && hasWorkerStartup) {
            log.info("Temporal persistence worker startup 경로가 준비되었습니다.");
            return;
        }

        List<String> reasons = new ArrayList<>();
        if (!hasServiceStubs) {
            reasons.add("WorkflowServiceStubs bean 없음 - target 설정 또는 Temporal 서비스 연결 구성을 확인하세요.");
        }
        if (!hasWorkflowClient) {
            reasons.add("WorkflowClient bean 없음 - service stubs 생성 실패 여부를 확인하세요.");
        }
        if (!hasWorkerFactory) {
            reasons.add("WorkerFactory bean 없음 - persistence worker 등록이 수행되지 않았습니다.");
        }
        if (!hasWorkerStartup) {
            reasons.add("TemporalWorkerStartup bean 없음 - startup bean 등록 또는 조건부 설정을 확인하세요.");
        }

        String[] beanNames = applicationContext.getBeanNamesForType(TemporalWorkerStartup.class);
        log.error(
                "Temporal persistence worker startup 준비가 불완전합니다. 원인 후보: {} | TemporalWorkerStartup bean names={}",
                reasons,
                List.of(beanNames)
        );
    }

    @Override
    public void onApplicationEvent(TemporalWorkerStartup.WorkerStartedEvent event) {
        refreshAfterWorkerStarted(event);
    }

    public void refreshAfterWorkerStarted(TemporalWorkerStartup.WorkerStartedEvent event) {
        refreshDispatchReadiness();
    }

    @Scheduled(fixedDelayString = "${app.temporal.readiness-interval-ms:5000}")
    public void refreshDispatchReadiness() {
        Instant observedAt = Instant.now();
        if (!properties.isEnabled()) {
            dispatchReadiness.block(
                    "TEMPORAL_DISABLED",
                    false,
                    ReferenceAnalysisDispatchReadiness.SystemInfoStatus.NOT_ATTEMPTED,
                    notAttemptedObservations(observedAt),
                    observedAt
            );
            return;
        }
        if (!dispatchReadiness.isMasterGateEnabled()) {
            dispatchReadiness.block(
                    "DISPATCH_MASTER_GATE_DISABLED",
                    false,
                    ReferenceAnalysisDispatchReadiness.SystemInfoStatus.NOT_ATTEMPTED,
                    notAttemptedObservations(observedAt),
                    observedAt
            );
            return;
        }
        if (!dispatchReadiness.isReferenceV2GateEnabled()) {
            dispatchReadiness.block(
                    "REFERENCE_V2_GATE_DISABLED",
                    false,
                    ReferenceAnalysisDispatchReadiness.SystemInfoStatus.NOT_ATTEMPTED,
                    notAttemptedObservations(observedAt),
                    observedAt
            );
            return;
        }
        TemporalWorkerStartup startup = temporalWorkerStartupProvider.getIfAvailable();
        WorkflowServiceStubs stubs = workflowServiceStubsProvider.getIfAvailable();
        if (startup == null || !startup.isStarted()) {
            dispatchReadiness.block(
                    "BACKEND_WORKER_NOT_READY",
                    false,
                    ReferenceAnalysisDispatchReadiness.SystemInfoStatus.NOT_ATTEMPTED,
                    notAttemptedObservations(observedAt),
                    observedAt
            );
            return;
        }
        if (stubs == null) {
            dispatchReadiness.block(
                    "TEMPORAL_FRONTEND_UNAVAILABLE",
                    true,
                    ReferenceAnalysisDispatchReadiness.SystemInfoStatus.NOT_ATTEMPTED,
                    notAttemptedObservations(observedAt),
                    observedAt
            );
            return;
        }

        ReferenceAnalysisDispatchReadiness.SystemInfoStatus systemInfoStatus;
        try {
            stubs.blockingStub()
                    .withDeadlineAfter(15, java.util.concurrent.TimeUnit.SECONDS)
                    .withWaitForReady()
                    .getSystemInfo(GetSystemInfoRequest.newBuilder().build());
            systemInfoStatus = ReferenceAnalysisDispatchReadiness.SystemInfoStatus.PASS;
        } catch (RuntimeException error) {
            dispatchReadiness.block(
                    "POLL_QUERY_FAILED",
                    true,
                    ReferenceAnalysisDispatchReadiness.SystemInfoStatus.BLOCKED,
                    notAttemptedObservations(observedAt),
                    observedAt
            );
            log.warn("Temporal dispatch readiness probe failed: code=POLL_QUERY_FAILED", error);
            return;
        }

        List<ReferenceAnalysisDispatchReadiness.QueueObservation> observations = new ArrayList<>();
        observations.add(observeQueue(
                stubs,
                properties.getReferenceIntelligenceLifecycleTaskQueue(),
                "WORKFLOW",
                "BACKEND",
                observedAt
        ));
        observations.add(observeQueue(
                stubs,
                properties.getReferenceIntelligencePersistenceTaskQueue(),
                "ACTIVITY",
                "BACKEND",
                observedAt
        ));
        observations.add(observeQueue(
                stubs,
                properties.getReferenceIntelligenceAnalysisTaskQueue(),
                "ACTIVITY",
                "AI",
                observedAt
        ));

        boolean queryError = observations.stream()
                .anyMatch(observation -> observation.observationStatus()
                        == ReferenceAnalysisDispatchReadiness.ObservationStatus.QUERY_ERROR);
        boolean allFresh = observations.stream().allMatch(
                ReferenceAnalysisDispatchReadiness.QueueObservation::fresh
        );
        if (queryError) {
            dispatchReadiness.block(
                    "POLL_QUERY_FAILED",
                    true,
                    systemInfoStatus,
                    observations,
                    observedAt
            );
        } else if (!allFresh) {
            dispatchReadiness.block(
                    "AI_POLLER_NOT_READY",
                    true,
                    systemInfoStatus,
                    observations,
                    observedAt
            );
        } else {
            dispatchReadiness.activate(
                    "TEMPORAL_DISPATCH_READY",
                    true,
                    systemInfoStatus,
                    observations,
                    observedAt
            );
        }
    }

    boolean hasFreshPoller(WorkflowServiceStubs stubs, String queue, TaskQueueType queueType) {
        return observeQueue(
                stubs,
                queue,
                queueType == TaskQueueType.TASK_QUEUE_TYPE_WORKFLOW ? "WORKFLOW" : "ACTIVITY",
                "BACKEND",
                Instant.now()
        ).fresh();
    }

    private ReferenceAnalysisDispatchReadiness.QueueObservation observeQueue(
            WorkflowServiceStubs stubs,
            String queue,
            String queueType,
            String owner,
            Instant observedAt
    ) {
        Instant cutoff = observedAt.minusSeconds(POLLER_FRESHNESS_SECONDS);
        try {
            TaskQueueType temporalQueueType = "WORKFLOW".equals(queueType)
                    ? TaskQueueType.TASK_QUEUE_TYPE_WORKFLOW
                    : TaskQueueType.TASK_QUEUE_TYPE_ACTIVITY;
            var response = stubs.blockingStub()
                    .withDeadlineAfter(5, java.util.concurrent.TimeUnit.SECONDS)
                    .describeTaskQueue(DescribeTaskQueueRequest.newBuilder()
                            .setNamespace(properties.getNamespace())
                            .setTaskQueue(TaskQueue.newBuilder().setName(queue).build())
                            .setTaskQueueType(temporalQueueType)
                            .setReportPollers(true)
                            .build());
            boolean pollerSeen = !response.getPollersList().isEmpty();
            Instant latestLastAccessAt = null;
            for (PollerInfo poller : response.getPollersList()) {
                var timestamp = poller.getLastAccessTime();
                if (timestamp.getSeconds() == 0 && timestamp.getNanos() == 0) {
                    continue;
                }
                Instant lastAccessAt = Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
                if (latestLastAccessAt == null || lastAccessAt.isAfter(latestLastAccessAt)) {
                    latestLastAccessAt = lastAccessAt;
                }
            }
            boolean fresh = latestLastAccessAt != null && !latestLastAccessAt.isBefore(cutoff);
            return new ReferenceAnalysisDispatchReadiness.QueueObservation(
                    queue,
                    queueType,
                    owner,
                    true,
                    ReferenceAnalysisDispatchReadiness.ObservationStatus.PASS,
                    pollerSeen,
                    fresh,
                    latestLastAccessAt,
                    cutoff
            );
        } catch (RuntimeException error) {
            log.warn("Temporal queue readiness probe failed: queue={} code=POLL_QUERY_FAILED", queue, error);
            return new ReferenceAnalysisDispatchReadiness.QueueObservation(
                    queue,
                    queueType,
                    owner,
                    true,
                    ReferenceAnalysisDispatchReadiness.ObservationStatus.QUERY_ERROR,
                    false,
                    false,
                    null,
                    cutoff
            );
        }
    }

    private List<ReferenceAnalysisDispatchReadiness.QueueObservation> notAttemptedObservations(Instant observedAt) {
        Instant cutoff = observedAt.minusSeconds(POLLER_FRESHNESS_SECONDS);
        return List.of(
                notAttempted(
                        properties.getReferenceIntelligenceLifecycleTaskQueue(),
                        "WORKFLOW",
                        "BACKEND",
                        cutoff
                ),
                notAttempted(
                        properties.getReferenceIntelligencePersistenceTaskQueue(),
                        "ACTIVITY",
                        "BACKEND",
                        cutoff
                ),
                notAttempted(
                        properties.getReferenceIntelligenceAnalysisTaskQueue(),
                        "ACTIVITY",
                        "AI",
                        cutoff
                )
        );
    }

    private ReferenceAnalysisDispatchReadiness.QueueObservation notAttempted(
            String queue,
            String queueType,
            String owner,
            Instant cutoff
    ) {
        return new ReferenceAnalysisDispatchReadiness.QueueObservation(
                queue,
                queueType,
                owner,
                true,
                ReferenceAnalysisDispatchReadiness.ObservationStatus.NOT_ATTEMPTED,
                false,
                false,
                null,
                cutoff
        );
    }
}
