package com.java.bukae.project.workflow;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowClientOptions;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisPipelineWorkflowImpl;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisTemporalActivities;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TemporalWorkflowProperties.class)
public class TemporalWorkflowConfig {

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(prefix = "app.temporal", name = "enabled", havingValue = "true")
    public WorkflowServiceStubs temporalWorkflowServiceStubs(TemporalWorkflowProperties properties) {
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
                "Temporal workflow gateway 생성: workflowTaskQueue={}, persistenceTaskQueue={}, workflowIdPrefix={}",
                properties.getProjectTaskQueue(),
                properties.getProjectPersistenceTaskQueue(),
                properties.getProjectWorkflowIdPrefix()
        );
        return new TemporalWorkflowGatewayImpl(workflowClient, properties);
    }

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnBean(WorkflowClient.class)
    public WorkerFactory temporalWorkerFactory(
            WorkflowClient workflowClient,
            TemporalWorkflowProperties properties,
            ProjectTemporalActivities projectTemporalActivities,
            ReferenceAnalysisTemporalActivities referenceAnalysisTemporalActivities
    ) {
        WorkerFactory workerFactory = WorkerFactory.newInstance(workflowClient);
        Worker lifecycleWorker = workerFactory.newWorker(properties.getProjectTaskQueue());
        lifecycleWorker.registerWorkflowImplementationTypes(ReferenceAnalysisPipelineWorkflowImpl.class);
        log.info("Reference analysis workflow 등록: taskQueue={}", properties.getProjectTaskQueue());
        Worker persistenceWorker = workerFactory.newWorker(properties.getProjectPersistenceTaskQueue());
        persistenceWorker.registerActivitiesImplementations(
                projectTemporalActivities,
                referenceAnalysisTemporalActivities
        );
        log.info("Temporal persistence worker 등록: taskQueue={}", properties.getProjectPersistenceTaskQueue());
        return workerFactory;
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.temporal", name = "enabled", havingValue = "true")
    public TemporalWorkerStartup temporalWorkerStartup(
            WorkerFactory workerFactory,
            TemporalWorkflowProperties properties
    ) {
        log.info(
                "Temporal worker startup bean 등록: persistenceTaskQueue={}, retryDelayMs={}",
                properties.getProjectPersistenceTaskQueue(),
                properties.getWorkerStartRetryDelayMs()
        );
        return new TemporalWorkerStartup(workerFactory, properties);
    }

    @Bean
    public TemporalRuntimeDiagnostics temporalRuntimeDiagnostics(
            ApplicationContext applicationContext,
            TemporalWorkflowProperties properties,
            org.springframework.beans.factory.ObjectProvider<WorkflowServiceStubs> workflowServiceStubsProvider,
            org.springframework.beans.factory.ObjectProvider<WorkflowClient> workflowClientProvider,
            org.springframework.beans.factory.ObjectProvider<WorkerFactory> workerFactoryProvider,
            org.springframework.beans.factory.ObjectProvider<TemporalWorkerStartup> temporalWorkerStartupProvider
    ) {
        return new TemporalRuntimeDiagnostics(
                applicationContext,
                properties,
                workflowServiceStubsProvider,
                workflowClientProvider,
                workerFactoryProvider,
                temporalWorkerStartupProvider
        );
    }

    @Bean
    @ConditionalOnMissingBean(TemporalWorkflowGateway.class)
    public TemporalWorkflowGateway noopTemporalWorkflowGateway() {
        return new NoopTemporalWorkflowGateway();
    }
}
