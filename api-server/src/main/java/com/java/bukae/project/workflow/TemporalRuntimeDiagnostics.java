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
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@RequiredArgsConstructor
public class TemporalRuntimeDiagnostics {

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

    @Scheduled(fixedDelayString = "${app.temporal.readiness-interval-ms:5000}")
    public void refreshDispatchReadiness() {
        if (!properties.isEnabled()) {
            dispatchReadiness.block("TEMPORAL_DISABLED");
            return;
        }
        if (!dispatchReadiness.isMasterGateEnabled()) {
            dispatchReadiness.block("DISPATCH_MASTER_GATE_DISABLED");
            return;
        }
        if (!dispatchReadiness.isReferenceV2GateEnabled()) {
            dispatchReadiness.block("REFERENCE_V2_GATE_DISABLED");
            return;
        }
        TemporalWorkerStartup startup = temporalWorkerStartupProvider.getIfAvailable();
        WorkflowServiceStubs stubs = workflowServiceStubsProvider.getIfAvailable();
        if (startup == null || !startup.isStarted()) {
            dispatchReadiness.block("BACKEND_WORKER_NOT_READY");
            return;
        }
        if (stubs == null) {
            dispatchReadiness.block("TEMPORAL_FRONTEND_UNAVAILABLE");
            return;
        }
        try {
            stubs.blockingStub()
                    .withDeadlineAfter(5, java.util.concurrent.TimeUnit.SECONDS)
                    .getSystemInfo(GetSystemInfoRequest.newBuilder().build());
            if (!hasFreshPoller(stubs, properties.getReferenceIntelligenceLifecycleTaskQueue(), TaskQueueType.TASK_QUEUE_TYPE_WORKFLOW)
                    || !hasFreshPoller(stubs, properties.getReferenceIntelligencePersistenceTaskQueue(), TaskQueueType.TASK_QUEUE_TYPE_ACTIVITY)
                    || !hasFreshPoller(stubs, properties.getReferenceIntelligenceAnalysisTaskQueue(), TaskQueueType.TASK_QUEUE_TYPE_ACTIVITY)) {
                dispatchReadiness.block("AI_POLLER_NOT_READY");
                return;
            }
            dispatchReadiness.activate("TEMPORAL_DISPATCH_READY");
        } catch (RuntimeException error) {
            dispatchReadiness.block("POLL_QUERY_FAILED");
            log.warn("Temporal dispatch readiness probe failed: code=POLL_QUERY_FAILED", error);
        }
    }

    boolean hasFreshPoller(WorkflowServiceStubs stubs, String queue, TaskQueueType queueType) {
        var response = stubs.blockingStub()
                .withDeadlineAfter(5, java.util.concurrent.TimeUnit.SECONDS)
                .describeTaskQueue(DescribeTaskQueueRequest.newBuilder()
                        .setNamespace(properties.getNamespace())
                        .setTaskQueue(TaskQueue.newBuilder().setName(queue).build())
                        .setTaskQueueType(queueType)
                        .setReportPollers(true)
                        .build());
        java.time.Instant cutoff = java.time.Instant.now().minusSeconds(POLLER_FRESHNESS_SECONDS);
        return response.getPollersList().stream()
                .map(PollerInfo::getLastAccessTime)
                .filter(timestamp -> timestamp.getSeconds() != 0 || timestamp.getNanos() != 0)
                .map(timestamp -> java.time.Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos()))
                .anyMatch(lastAccess -> !lastAccess.isBefore(cutoff));
    }
}
