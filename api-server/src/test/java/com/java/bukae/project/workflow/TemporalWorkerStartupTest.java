package com.java.bukae.project.workflow;

import io.temporal.worker.WorkerFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

class TemporalWorkerStartupTest {

    @Test
    @DisplayName("애플리케이션 준비 이벤트 이후 Temporal worker start를 비동기로 호출해야 한다")
    void startAsync_shouldStartWorkerFactory() {
        WorkerFactory workerFactory = mock(WorkerFactory.class);
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setWorkerStartRetryDelayMs(10L);
        TemporalWorkerStartup startup = new TemporalWorkerStartup(workerFactory, properties);

        startup.startAsync();

        verify(workerFactory, timeout(2000)).start();
        startup.shutdown();
    }
}
