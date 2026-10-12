package com.java.bukae.project.workflow;

import com.java.bukae.project.workflow.reference.ReferenceAnalysisPipelineWorkflow;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisPipelineWorkflowImpl;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisTemporalActivities;
import io.temporal.activity.ActivityInterface;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.worker.WorkerFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.assertj.core.api.Assertions.assertThat;

class TemporalWorkerStartupTest {

    @Test
    void persistenceConcurrencyDefaultsToSixteenAndSupportsIndependentOverride() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        assertThat(TemporalWorkflowConfig.persistenceWorkerOptions(properties)
                .getMaxConcurrentActivityExecutionSize()).isEqualTo(16);
        properties.setPersistenceMaxConcurrentActivities(7);
        assertThat(TemporalWorkflowConfig.persistenceWorkerOptions(properties)
                .getMaxConcurrentActivityExecutionSize()).isEqualTo(7);
        properties.setPersistenceMaxConcurrentActivities(0);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> TemporalWorkflowConfig.persistenceWorkerOptions(properties))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("애플리케이션 준비 이벤트 이후 Temporal worker start를 비동기로 호출해야 한다")
    void startAsync_shouldStartWorkerFactory() {
        WorkerFactory workerFactory = mock(WorkerFactory.class);
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setWorkerStartRetryDelayMs(10L);
        TemporalWorkerStartup startup = new TemporalWorkerStartup(
                workerFactory,
                properties,
                new DirectExecutorService()
        );

        startup.startAsync();

        verify(workerFactory).start();
        startup.shutdown();
    }

    @Test
    @DisplayName("worker startup state는 start 성공 후 true이고 shutdown 후 false여야 한다")
    void lifecycleState_shouldReflectShutdown() {
        WorkerFactory workerFactory = mock(WorkerFactory.class);
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        TemporalWorkerStartup startup = new TemporalWorkerStartup(
                workerFactory,
                properties,
                new DirectExecutorService()
        );

        startup.startAsync();

        assertThat(startup.isStarted()).isTrue();
        startup.shutdown();
        assertThat(startup.isStarted()).isFalse();
    }

    @Test
    @DisplayName("worker start 완료 이벤트는 start 성공과 started=true 이후에 발행되어야 한다")
    void successfulStart_shouldPublishCompletionEventAfterStarted() {
        WorkerFactory workerFactory = mock(WorkerFactory.class);
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        AtomicReference<TemporalWorkerStartup.WorkerStartedEvent> published = new AtomicReference<>();
        ApplicationEventPublisher eventPublisher = event ->
                published.set((TemporalWorkerStartup.WorkerStartedEvent) event);
        TemporalWorkerStartup startup = new TemporalWorkerStartup(
                workerFactory,
                properties,
                new DirectExecutorService(),
                eventPublisher
        );

        startup.startAsync();

        assertThat(published.get()).isNotNull();
        assertThat(published.get().source()).isSameAs(startup);
        assertThat(published.get().source().isStarted()).isTrue();
        verify(workerFactory).start();
        startup.shutdown();
    }

    @Test
    @DisplayName("Reference workflow와 persistence activity는 기존 worker 분리 경계에 등록 가능한 계약이어야 한다")
    void referenceWorkflowRegistration_shouldExposeVersionedInterfaces() {
        assertThat(ReferenceAnalysisPipelineWorkflow.class.getAnnotation(WorkflowInterface.class))
                .isNotNull();
        assertThat(ReferenceAnalysisPipelineWorkflowImpl.class)
                .isAssignableTo(ReferenceAnalysisPipelineWorkflow.class);
        assertThat(ReferenceAnalysisTemporalActivities.class.getAnnotation(ActivityInterface.class))
                .isNotNull();
        assertThat(TemporalWorkflowConfig.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("temporalWorkerFactory")
                        && java.util.Arrays.asList(method.getParameterTypes())
                        .contains(ReferenceAnalysisTemporalActivities.class));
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
