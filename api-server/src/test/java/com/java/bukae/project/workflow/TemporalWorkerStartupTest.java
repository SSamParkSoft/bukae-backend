package com.java.bukae.project.workflow;

import io.temporal.worker.WorkerFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class TemporalWorkerStartupTest {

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
