package com.java.bukae.project.workflow;

import io.temporal.client.WorkflowClient;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.worker.WorkerFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.event.EventListener;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@RequiredArgsConstructor
public class TemporalRuntimeDiagnostics {

    private final ApplicationContext applicationContext;
    private final TemporalWorkflowProperties properties;
    private final ObjectProvider<WorkflowServiceStubs> workflowServiceStubsProvider;
    private final ObjectProvider<WorkflowClient> workflowClientProvider;
    private final ObjectProvider<WorkerFactory> workerFactoryProvider;
    private final ObjectProvider<TemporalWorkerStartup> temporalWorkerStartupProvider;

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
}
