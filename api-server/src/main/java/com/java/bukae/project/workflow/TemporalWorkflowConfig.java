package com.java.bukae.project.workflow;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowClientOptions;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerOptions;
import io.temporal.worker.WorkerFactory;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisPipelineWorkflowImpl;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisTemporalActivities;
import lombok.extern.slf4j.Slf4j;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisTemporalActivities;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisTemporalActivitiesImpl;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisWorkflowImpl;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TemporalWorkflowProperties.class)
public class TemporalWorkflowConfig {

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(prefix = "app.temporal", name = "enabled", havingValue = "true")
    public WorkflowServiceStubs temporalWorkflowServiceStubs(TemporalWorkflowProperties properties) {
        if (properties.getTarget() == null || properties.getTarget().isBlank()) {
            throw new IllegalStateException("APP_TEMPORAL_TARGET must be set when Temporal is enabled");
        }
        log.info("Temporal service stubs 생성: target={}", properties.getTarget());
        WorkflowServiceStubsOptions options = WorkflowServiceStubsOptions.newBuilder()
                .setTarget(properties.getTarget())
                .build();
        return WorkflowServiceStubs.newServiceStubs(options);
    }

    @Bean
    @ConditionalOnBean(WorkflowServiceStubs.class)
    public WorkflowClient temporalWorkflowClient(
            WorkflowServiceStubs workflowServiceStubs,
            TemporalWorkflowProperties properties
    ) {
        log.info("Temporal workflow client 생성: namespace={}", properties.getNamespace());
        WorkflowClientOptions options = WorkflowClientOptions.newBuilder()
                .setNamespace(properties.getNamespace())
                .build();
        return WorkflowClient.newInstance(workflowServiceStubs, options);
    }

    @Bean
    @ConditionalOnBean(WorkflowClient.class)
    public TemporalWorkflowGateway temporalWorkflowGateway(
            WorkflowClient workflowClient,
            TemporalWorkflowProperties properties
    ) {
        log.info(
                "Retired project workflow gateway 생성: cancellationWorkflowIdPrefix={}",
                properties.getProjectWorkflowIdPrefix()
        );
        return new TemporalWorkflowGatewayImpl(workflowClient, properties);
    }

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnBean(WorkflowClient.class)
    public WorkerFactory temporalWorkerFactory(
            WorkflowClient workflowClient,
            TemporalWorkflowProperties properties,
            ReferenceAnalysisTemporalActivities referenceAnalysisTemporalActivities,
            CommonReferenceAnalysisTemporalActivities commonReferenceAnalysisTemporalActivities
    ) {
        WorkerFactory workerFactory = WorkerFactory.newInstance(workflowClient);
        // Only current reference analysis and ideation workflows/persistence are polled.
        // Legacy ProjectWorkflow execution and project-persistence are retired.
        Worker referenceLifecycleWorker = workerFactory.newWorker(properties.getReferenceIntelligenceLifecycleTaskQueue());
        referenceLifecycleWorker.registerWorkflowImplementationTypes(
                ReferenceAnalysisPipelineWorkflowImpl.class,
                CommonReferenceAnalysisWorkflowImpl.class);
        log.info("Reference/Common workflow worker 등록: taskQueue={}", properties.getReferenceIntelligenceLifecycleTaskQueue());
        Worker referencePersistenceWorker = workerFactory.newWorker(
                properties.getReferenceIntelligencePersistenceTaskQueue(), persistenceWorkerOptions(properties));
        referencePersistenceWorker.registerActivitiesImplementations(
                referenceAnalysisTemporalActivities, commonReferenceAnalysisTemporalActivities);
        log.info("Reference/Common persistence worker 등록: taskQueue={}, maxConcurrentActivities={}",
                properties.getReferenceIntelligencePersistenceTaskQueue(), properties.getPersistenceMaxConcurrentActivities());
        return workerFactory;
    }

    static WorkerOptions persistenceWorkerOptions(TemporalWorkflowProperties properties) {
        int concurrency = properties.getPersistenceMaxConcurrentActivities();
        if (concurrency < 1) {
            throw new IllegalArgumentException("Temporal persistence activity concurrency must be positive");
        }
        return WorkerOptions.newBuilder().setMaxConcurrentActivityExecutionSize(concurrency).build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.temporal", name = "enabled", havingValue = "true")
    public TemporalWorkerStartup temporalWorkerStartup(
            WorkerFactory workerFactory,
            TemporalWorkflowProperties properties,
            ApplicationEventPublisher eventPublisher
    ) {
        log.info(
                "Temporal worker startup bean 등록: persistenceTaskQueue={}, retryDelayMs={}",
                properties.getReferenceIntelligencePersistenceTaskQueue(),
                properties.getWorkerStartRetryDelayMs()
        );
        return new TemporalWorkerStartup(workerFactory, properties, eventPublisher);
    }

    @Bean
    public TemporalRuntimeDiagnostics temporalRuntimeDiagnostics(
            ApplicationContext applicationContext,
            TemporalWorkflowProperties properties,
            org.springframework.beans.factory.ObjectProvider<WorkflowServiceStubs> workflowServiceStubsProvider,
            org.springframework.beans.factory.ObjectProvider<WorkflowClient> workflowClientProvider,
            org.springframework.beans.factory.ObjectProvider<WorkerFactory> workerFactoryProvider,
            org.springframework.beans.factory.ObjectProvider<TemporalWorkerStartup> temporalWorkerStartupProvider,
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

    @Bean
    @ConditionalOnMissingBean(TemporalWorkflowGateway.class)
    public TemporalWorkflowGateway noopTemporalWorkflowGateway() {
        return new NoopTemporalWorkflowGateway();
    }
}
