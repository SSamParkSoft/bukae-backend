package com.java.bukae.project.workflow;

import io.temporal.worker.WorkerFactory;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.boot.context.event.ApplicationReadyEvent;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.temporal", name = "enabled", havingValue = "true")
@ConditionalOnBean(WorkerFactory.class)
public class TemporalWorkerStartup {

    private final WorkerFactory workerFactory;
    private final TemporalWorkflowProperties properties;
    private final AtomicBoolean started = new AtomicBoolean(false);
    private final AtomicBoolean stopped = new AtomicBoolean(false);
    private final ExecutorService executor = Executors.newSingleThreadExecutor((task) -> {
        Thread thread = new Thread(task, "temporal-worker-startup");
        thread.setDaemon(true);
        return thread;
    });

    @EventListener(ApplicationReadyEvent.class)
    public void startAsync() {
        executor.submit(this::runStartLoop);
    }

    private void runStartLoop() {
        long retryDelayMs = Math.max(1000L, properties.getWorkerStartRetryDelayMs());

        while (!stopped.get() && !started.get()) {
            try {
                log.info("Temporal worker 시작 시도 중...");
                workerFactory.start();
                started.set(true);
                log.info("Temporal worker 시작 완료");
                return;
            } catch (Exception error) {
                log.warn("Temporal worker 시작 실패. {}ms 후 재시도합니다. 원인: {}",
                        retryDelayMs, error.getMessage());
                sleep(retryDelayMs);
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        stopped.set(true);
        executor.shutdownNow();

        if (started.get()) {
            workerFactory.shutdown();
        }

        try {
            executor.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    private void sleep(long delayMs) {
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            stopped.set(true);
        }
    }
}
