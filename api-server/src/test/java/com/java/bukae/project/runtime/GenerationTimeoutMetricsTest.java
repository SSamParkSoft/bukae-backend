package com.java.bukae.project.runtime;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;

class GenerationTimeoutMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void constructor_preRegistersAllBoundedTimeoutSeriesAtZero() {
        new GenerationTimeoutMetrics(registry);

        assertThat(counter("generation_queue_timeout").count()).isZero();
        assertThat(counter("generation_processing_timeout").count()).isZero();
        assertThat(counter("generation_deadline_timeout").count()).isZero();
    }

    @Test
    void recordAppliedTimeoutAfterCommit_incrementsOnlyMatchingCommittedGenerationTimeout() {
        GenerationTimeoutMetrics metrics = new GenerationTimeoutMetrics(registry);
        TransactionSynchronizationManager.initSynchronization();

        metrics.recordAppliedTimeoutAfterCommit("generation", "generation_processing_timeout");
        metrics.recordAppliedTimeoutAfterCommit("generation", "unknown");
        metrics.recordAppliedTimeoutAfterCommit("planning", "generation_queue_timeout");

        assertThat(counter("generation_processing_timeout").count()).isZero();
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        assertThat(counter("generation_processing_timeout").count()).isEqualTo(1d);
        assertThat(counter("generation_queue_timeout").count()).isZero();
    }

    @Test
    void recordAppliedTimeoutAfterCommit_withoutTransactionDoesNotCount() {
        GenerationTimeoutMetrics metrics = new GenerationTimeoutMetrics(registry);

        metrics.recordAppliedTimeoutAfterCommit("generation", "generation_queue_timeout");

        assertThat(counter("generation_queue_timeout").count()).isZero();
    }

    private Counter counter(String category) {
        return registry.find(GenerationTimeoutMetrics.METRIC_NAME)
                .tag("source", "generation")
                .tag("failure_category", category)
                .counter();
    }
}
