package com.java.bukae.project.workflow;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowClientOptions;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TemporalWorkflowProperties.class)
public class TemporalWorkflowConfig {

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(prefix = "app.temporal", name = "enabled", havingValue = "true")
    public WorkflowServiceStubs temporalWorkflowServiceStubs(TemporalWorkflowProperties properties) {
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
        return new TemporalWorkflowGatewayImpl(workflowClient, properties);
    }

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    @ConditionalOnBean(WorkflowClient.class)
    public WorkerFactory temporalWorkerFactory(
            WorkflowClient workflowClient,
            TemporalWorkflowProperties properties,
            ProjectTemporalActivities projectTemporalActivities
    ) {
        WorkerFactory workerFactory = WorkerFactory.newInstance(workflowClient);
        Worker persistenceWorker = workerFactory.newWorker(properties.getProjectPersistenceTaskQueue());
        persistenceWorker.registerActivitiesImplementations(projectTemporalActivities);
        return workerFactory;
    }

    @Bean
    @ConditionalOnMissingBean(TemporalWorkflowGateway.class)
    public TemporalWorkflowGateway noopTemporalWorkflowGateway() {
        return new NoopTemporalWorkflowGateway();
    }
}
