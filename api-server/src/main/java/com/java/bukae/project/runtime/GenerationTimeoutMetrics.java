package com.java.bukae.project.runtime;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;
import java.util.stream.Collectors;

/** Publishes only committed, terminal generation-timeout outcomes. */
@Component
public class GenerationTimeoutMetrics {

    static final String METRIC_NAME = "bukae.reference.guide.generation.timeout";
    private static final String SOURCE = "generation";
    private static final Map<String, String> CATEGORIES = Map.of(
            "generation_queue_timeout", "generation_queue_timeout",
            "generation_processing_timeout", "generation_processing_timeout",
            "generation_deadline_timeout", "generation_deadline_timeout"
    );

    private final Map<String, Counter> counters;

    public GenerationTimeoutMetrics(MeterRegistry meterRegistry) {
        counters = CATEGORIES.keySet().stream().collect(Collectors.toUnmodifiableMap(
                category -> category,
                category -> Counter.builder(METRIC_NAME)
                        .tag("source", SOURCE)
                        .tag("failure_category", category)
                        .register(meterRegistry)
        ));
    }

    public void recordAppliedTimeoutAfterCommit(String failureSource, String failureCategory) {
        Counter counter = "generation".equals(failureSource) ? counters.get(failureCategory) : null;
        if (counter == null || !TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                counter.increment();
            }
        });
    }
}
