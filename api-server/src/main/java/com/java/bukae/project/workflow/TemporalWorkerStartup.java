package com.java.bukae.project.workflow;

import io.temporal.worker.WorkerFactory;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
public class TemporalWorkerStartup {

    private final WorkerFactory workerFactory;
    private final TemporalWorkflowProperties properties;
    private final ExecutorService executor;
    private final ApplicationEventPublisher eventPublisher;
    private final AtomicBoolean started = new AtomicBoolean(false);
    private final AtomicBoolean stopped = new AtomicBoolean(false);

    public TemporalWorkerStartup(
            WorkerFactory workerFactory,
            TemporalWorkflowProperties properties
    ) {
        this(workerFactory, properties, Executors.newSingleThreadExecutor((task) -> {
            Thread thread = new Thread(task, "temporal-worker-startup");
            thread.setDaemon(true);
            return thread;
        }), event -> { });
    }

    public TemporalWorkerStartup(
            WorkerFactory workerFactory,
            TemporalWorkflowProperties properties,
            ApplicationEventPublisher eventPublisher
    ) {
        this(workerFactory, properties, Executors.newSingleThreadExecutor((task) -> {
            Thread thread = new Thread(task, "temporal-worker-startup");
            thread.setDaemon(true);
            return thread;
        }), eventPublisher);
    }

    TemporalWorkerStartup(
            WorkerFactory workerFactory,
            TemporalWorkflowProperties properties,
            ExecutorService executor
    ) {
        this(workerFactory, properties, executor, event -> { });
    }

    TemporalWorkerStartup(
            WorkerFactory workerFactory,
            TemporalWorkflowProperties properties,
            ExecutorService executor,
            ApplicationEventPublisher eventPublisher
    ) {
        this.workerFactory = workerFactory;
        this.properties = properties;
        this.executor = executor;
        this.eventPublisher = eventPublisher;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startAsync() {
        log.info(
                "Temporal worker startup 비동기 루프 예약: target={} namespace={} persistenceTaskQueue={} retryDelayMs={}",
                properties.getTarget(),
                properties.getNamespace(),
                properties.getReferenceIntelligencePersistenceTaskQueue(),
                properties.getWorkerStartRetryDelayMs()
        );
        executor.submit(this::runStartLoop);
    }

    public boolean isStarted() {
        return started.get();
    }

    private void runStartLoop() {
        long retryDelayMs = Math.max(1000L, properties.getWorkerStartRetryDelayMs());

        while (!stopped.get() && !started.get()) {
            try {
                log.info(
                        "Temporal worker 시작 시도 중... target={} namespace={} persistenceTaskQueue={}",
                        properties.getTarget(),
                        properties.getNamespace(),
                        properties.getReferenceIntelligencePersistenceTaskQueue()
                );
                workerFactory.start();
                started.set(true);
                eventPublisher.publishEvent(new WorkerStartedEvent(this));
                log.info(
                        "Temporal worker 시작 완료: persistenceTaskQueue={}",
                        properties.getReferenceIntelligencePersistenceTaskQueue()
                );
                return;
            } catch (Exception error) {
                Throwable rootCause = rootCauseOf(error);
                log.warn(
                        "Temporal worker 시작 실패. {}ms 후 재시도합니다. target={} namespace={} persistenceTaskQueue={} errorType={} rootCauseType={} rootCauseMessage={}",
                        retryDelayMs,
                        properties.getTarget(),
                        properties.getNamespace(),
                        properties.getReferenceIntelligencePersistenceTaskQueue(),
                        error.getClass().getName(),
                        rootCause.getClass().getName(),
                        rootCause.getMessage(),
                        error
                );
                sleep(retryDelayMs);
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        stopped.set(true);
        executor.shutdownNow();

        if (started.get()) {
            log.info("Temporal worker shutdown 시작");
            workerFactory.shutdown();
            started.set(false);
        } else {
            log.info("Temporal worker shutdown: workerFactory는 아직 시작되지 않았습니다.");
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

    private Throwable rootCauseOf(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    public static final class WorkerStartedEvent extends ApplicationEvent {
        public WorkerStartedEvent(TemporalWorkerStartup source) {
            super(source);
        }

        public TemporalWorkerStartup source() {
            return (TemporalWorkerStartup) getSource();
        }
    }
}
