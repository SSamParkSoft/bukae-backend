package com.java.bukae.observability.service;

import com.java.bukae.observability.repository.AiObservabilityEventRepository;
import com.java.bukae.observability.repository.ProductEventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Tags;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

@Slf4j
@Component
public class ObservabilityMetricsPublisher {

    private final ProductEventRepository productEventRepository;
    private final AiObservabilityEventRepository aiObservabilityEventRepository;
    private final MultiGauge productEventsByName;
    private final MultiGauge productEventsByStep;
    private final MultiGauge productEventsByCategory;
    private final MultiGauge aiEventsByName;
    private final MultiGauge aiEventsByPrompt;
    private final MultiGauge aiEventsByModel;
    private final MultiGauge aiFailures;
    private final MultiGauge aiEstimatedCostByPrompt;
    private final MultiGauge aiAverageLatencyByPrompt;
    private final MultiGauge aiTokensByPrompt;
    private final MultiGauge aiCacheHitRatioByPrompt;
    private final MultiGauge aiLatencyPercentileByPrompt;

    @Value("${app.observability.metrics.enabled:true}")
    private boolean metricsEnabled;

    @Value("${app.observability.metrics.window-minutes:60}")
    private long windowMinutes;

    public ObservabilityMetricsPublisher(
            ProductEventRepository productEventRepository,
            AiObservabilityEventRepository aiObservabilityEventRepository,
            MeterRegistry meterRegistry
    ) {
        this.productEventRepository = productEventRepository;
        this.aiObservabilityEventRepository = aiObservabilityEventRepository;
        this.productEventsByName = MultiGauge.builder("bukae_product_events_window_total")
                .description("Product events in the rolling observability window by event name")
                .register(meterRegistry);
        this.productEventsByStep = MultiGauge.builder("bukae_product_events_by_step_window_total")
                .description("Product events in the rolling observability window by workflow step")
                .register(meterRegistry);
        this.productEventsByCategory = MultiGauge.builder("bukae_product_events_by_category_window_total")
                .description("Product events in the rolling observability window by content category")
                .register(meterRegistry);
        this.aiEventsByName = MultiGauge.builder("bukae_ai_events_window_total")
                .description("AI observability events in the rolling observability window by event name")
                .register(meterRegistry);
        this.aiEventsByPrompt = MultiGauge.builder("bukae_ai_events_by_prompt_window_total")
                .description("AI observability events in the rolling observability window by prompt")
                .register(meterRegistry);
        this.aiEventsByModel = MultiGauge.builder("bukae_ai_events_by_model_window_total")
                .description("AI observability events in the rolling observability window by model")
                .register(meterRegistry);
        this.aiFailures = MultiGauge.builder("bukae_ai_failures_window_total")
                .description("AI failures in the rolling observability window by stage and category")
                .register(meterRegistry);
        this.aiEstimatedCostByPrompt = MultiGauge.builder("bukae_ai_estimated_cost_usd_window_total")
                .description("Estimated AI cost in USD in the rolling observability window by prompt and model")
                .register(meterRegistry);
        this.aiAverageLatencyByPrompt = MultiGauge.builder("bukae_ai_latency_ms_avg_window")
                .description("Average AI call latency in milliseconds in the rolling observability window by prompt")
                .register(meterRegistry);
        this.aiTokensByPrompt = MultiGauge.builder("bukae_ai_tokens_window_total")
                .description("AI token totals in the rolling observability window by prompt, model, and token type")
                .register(meterRegistry);
        this.aiCacheHitRatioByPrompt = MultiGauge.builder("bukae_ai_cache_hit_ratio_window")
                .description("AI cached input token ratio in the rolling observability window by prompt and model")
                .register(meterRegistry);
        this.aiLatencyPercentileByPrompt = MultiGauge.builder("bukae_ai_latency_ms_percentile_window")
                .description("AI latency percentiles in milliseconds in the rolling observability window by prompt")
                .register(meterRegistry);
    }

    @PostConstruct
    void publishInitialSnapshot() {
        refreshMetrics();
    }

    @Scheduled(
            fixedDelayString = "${app.observability.metrics.refresh-interval-ms:60000}",
            initialDelayString = "${app.observability.metrics.initial-delay-ms:15000}"
    )
    public void refreshMetrics() {
        if (!metricsEnabled) {
            return;
        }
        LocalDateTime since = LocalDateTime.now().minusMinutes(Math.max(1, windowMinutes));
        try {
            productEventsByName.register(singleLabelRows(
                    productEventRepository.countByEventNameSince(since),
                    "event_name",
                    ProductEventRepository.EventCount::getLabel,
                    row -> row.getCount(),
                    MergeMode.SUM
            ), true);
            productEventsByStep.register(singleLabelRows(
                    productEventRepository.countByWorkflowStepSince(since),
                    "workflow_step",
                    ProductEventRepository.EventCount::getLabel,
                    row -> row.getCount(),
                    MergeMode.SUM
            ), true);
            productEventsByCategory.register(singleLabelRows(
                    productEventRepository.countByCategorySince(since),
                    "category",
                    ProductEventRepository.EventCount::getLabel,
                    row -> row.getCount(),
                    MergeMode.SUM
            ), true);

            aiEventsByName.register(singleLabelRows(
                    aiObservabilityEventRepository.countByEventNameSince(since),
                    "event_name",
                    AiObservabilityEventRepository.EventCount::getLabel,
                    row -> row.getCount(),
                    MergeMode.SUM
            ), true);
            aiEventsByPrompt.register(singleLabelRows(
                    aiObservabilityEventRepository.countByPromptNameSince(since),
                    "prompt_name",
                    AiObservabilityEventRepository.EventCount::getLabel,
                    row -> row.getCount(),
                    MergeMode.SUM
            ), true);
            aiEventsByModel.register(singleLabelRows(
                    aiObservabilityEventRepository.countByModelNameSince(since),
                    "model_name",
                    AiObservabilityEventRepository.EventCount::getLabel,
                    row -> row.getCount(),
                    MergeMode.SUM
            ), true);
            aiFailures.register(twoLabelRows(
                    aiObservabilityEventRepository.countFailuresSince(since),
                    "stage",
                    AiObservabilityEventRepository.FailureCount::getStage,
                    "failure_category",
                    AiObservabilityEventRepository.FailureCount::getFailureCategory,
                    row -> row.getCount(),
                    MergeMode.SUM
            ), true);
            aiEstimatedCostByPrompt.register(twoLabelRows(
                    aiObservabilityEventRepository.sumEstimatedCostByPromptSince(since),
                    "prompt_name",
                    AiObservabilityEventRepository.CostByPrompt::getPromptName,
                    "model_name",
                    AiObservabilityEventRepository.CostByPrompt::getModelName,
                    row -> safeDouble(row.getEstimatedCostUsd()),
                    MergeMode.SUM
            ), true);
            aiAverageLatencyByPrompt.register(singleLabelRows(
                    aiObservabilityEventRepository.averageLatencyByPromptSince(since),
                    "prompt_name",
                    AiObservabilityEventRepository.LatencyByPrompt::getPromptName,
                    row -> row.getAverageLatencyMs() == null ? 0.0d : row.getAverageLatencyMs(),
                    MergeMode.AVERAGE
            ), true);
            List<AiObservabilityEventRepository.TokenByPrompt> tokenRows =
                    aiObservabilityEventRepository.sumTokensByPromptSince(since);
            aiTokensByPrompt.register(tokenRows(tokenRows), true);
            aiCacheHitRatioByPrompt.register(cacheRatioRows(tokenRows), true);
            aiLatencyPercentileByPrompt.register(latencyPercentileRows(
                    aiObservabilityEventRepository.percentileLatencyByPromptSince(since)
            ), true);
        } catch (RuntimeException exception) {
            log.warn("observability metrics refresh 실패: type={} message={}",
                    exception.getClass().getSimpleName(), exception.getMessage());
        }
    }

    private Tag tag(String key, String value) {
        return Tag.of(key, normalizeLabelValue(value));
    }

    private String normalizeLabelValue(String value) {
        String normalized = String.valueOf(value == null || value.isBlank() ? "unknown" : value)
                .trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_:.-]", "_");
        if (normalized.length() > 80) {
            return normalized.substring(0, 80);
        }
        return normalized;
    }

    private double safeDouble(BigDecimal value) {
        return value == null ? 0.0d : value.doubleValue();
    }

    private <T> List<MultiGauge.Row<?>> singleLabelRows(
            List<T> sourceRows,
            String tagName,
            Function<T, String> labelValue,
            ToDoubleFunction<T> metricValue,
            MergeMode mergeMode
    ) {
        Map<String, GaugeAccumulator> rows = new LinkedHashMap<>();
        for (T sourceRow : sourceRows) {
            Tags tags = Tags.of(tag(tagName, labelValue.apply(sourceRow)));
            accumulate(rows, tags, metricValue.applyAsDouble(sourceRow), mergeMode);
        }
        return toGaugeRows(rows);
    }

    private <T> List<MultiGauge.Row<?>> twoLabelRows(
            List<T> sourceRows,
            String firstTagName,
            Function<T, String> firstLabelValue,
            String secondTagName,
            Function<T, String> secondLabelValue,
            ToDoubleFunction<T> metricValue,
            MergeMode mergeMode
    ) {
        Map<String, GaugeAccumulator> rows = new LinkedHashMap<>();
        for (T sourceRow : sourceRows) {
            Tags tags = Tags.of(
                    tag(firstTagName, firstLabelValue.apply(sourceRow)),
                    tag(secondTagName, secondLabelValue.apply(sourceRow))
            );
            accumulate(rows, tags, metricValue.applyAsDouble(sourceRow), mergeMode);
        }
        return toGaugeRows(rows);
    }

    private List<MultiGauge.Row<?>> tokenRows(List<AiObservabilityEventRepository.TokenByPrompt> sourceRows) {
        Map<String, GaugeAccumulator> rows = new LinkedHashMap<>();
        for (AiObservabilityEventRepository.TokenByPrompt sourceRow : sourceRows) {
            accumulateTokenRow(rows, sourceRow, "input", sourceRow.getInputTokens());
            accumulateTokenRow(rows, sourceRow, "output", sourceRow.getOutputTokens());
            accumulateTokenRow(rows, sourceRow, "cached", sourceRow.getCachedTokens());
            accumulateTokenRow(rows, sourceRow, "billable_input", sourceRow.getBillableInputTokens());
            accumulateTokenRow(rows, sourceRow, "billable_output", sourceRow.getBillableOutputTokens());
        }
        return toGaugeRows(rows);
    }

    private void accumulateTokenRow(
            Map<String, GaugeAccumulator> rows,
            AiObservabilityEventRepository.TokenByPrompt row,
            String tokenType,
            Long value
    ) {
        Tags tags = Tags.of(
                tag("prompt_name", row.getPromptName()),
                tag("model_name", row.getModelName()),
                tag("token_type", tokenType)
        );
        accumulate(rows, tags, value == null ? 0.0d : value.doubleValue(), MergeMode.SUM);
    }

    private List<MultiGauge.Row<?>> cacheRatioRows(List<AiObservabilityEventRepository.TokenByPrompt> sourceRows) {
        Map<String, TokenAccumulator> rows = new LinkedHashMap<>();
        for (AiObservabilityEventRepository.TokenByPrompt sourceRow : sourceRows) {
            Tags tags = Tags.of(
                    tag("prompt_name", sourceRow.getPromptName()),
                    tag("model_name", sourceRow.getModelName())
            );
            String key = tagsKey(tags);
            TokenAccumulator accumulator = rows.computeIfAbsent(key, ignored -> new TokenAccumulator(tags));
            accumulator.add(
                    sourceRow.getInputTokens() == null ? 0L : sourceRow.getInputTokens(),
                    sourceRow.getCachedTokens() == null ? 0L : sourceRow.getCachedTokens()
            );
        }
        return rows.values().stream()
                .<MultiGauge.Row<?>>map(row -> MultiGauge.Row.of(row.tags(), row.cacheHitRatio()))
                .toList();
    }

    private List<MultiGauge.Row<?>> latencyPercentileRows(
            List<AiObservabilityEventRepository.LatencyPercentileByPrompt> sourceRows
    ) {
        Map<String, GaugeAccumulator> rows = new LinkedHashMap<>();
        for (AiObservabilityEventRepository.LatencyPercentileByPrompt sourceRow : sourceRows) {
            accumulateLatencyPercentileRow(rows, sourceRow.getPromptName(), "0.5", sourceRow.getP50LatencyMs());
            accumulateLatencyPercentileRow(rows, sourceRow.getPromptName(), "0.95", sourceRow.getP95LatencyMs());
        }
        return toGaugeRows(rows);
    }

    private void accumulateLatencyPercentileRow(
            Map<String, GaugeAccumulator> rows,
            String promptName,
            String quantile,
            Double value
    ) {
        Tags tags = Tags.of(
                tag("prompt_name", promptName),
                tag("quantile", quantile)
        );
        accumulate(rows, tags, value == null ? 0.0d : value, MergeMode.AVERAGE);
    }

    private void accumulate(
            Map<String, GaugeAccumulator> rows,
            Tags tags,
            double value,
            MergeMode mergeMode
    ) {
        String key = tagsKey(tags);
        GaugeAccumulator accumulator = rows.computeIfAbsent(key, ignored -> new GaugeAccumulator(tags));
        accumulator.add(value, mergeMode);
    }

    private String tagsKey(Tags tags) {
        StringBuilder builder = new StringBuilder();
        tags.forEach(tag -> builder
                .append(tag.getKey())
                .append('=')
                .append(tag.getValue())
                .append('|'));
        return builder.toString();
    }

    private List<MultiGauge.Row<?>> toGaugeRows(Map<String, GaugeAccumulator> rows) {
        return rows.values().stream()
                .<MultiGauge.Row<?>>map(row -> MultiGauge.Row.of(row.tags(), row.value()))
                .toList();
    }

    private enum MergeMode {
        SUM,
        AVERAGE
    }

    private static final class GaugeAccumulator {
        private final Tags tags;
        private double sum;
        private long count;

        private GaugeAccumulator(Tags tags) {
            this.tags = tags;
        }

        private void add(double value, MergeMode mergeMode) {
            if (mergeMode == MergeMode.AVERAGE) {
                sum += value;
                count++;
                return;
            }
            sum += value;
            count = 1L;
        }

        private Tags tags() {
            return tags;
        }

        private double value() {
            return count <= 1L ? sum : sum / count;
        }
    }

    private static final class TokenAccumulator {
        private final Tags tags;
        private long inputTokens;
        private long cachedTokens;

        private TokenAccumulator(Tags tags) {
            this.tags = tags;
        }

        private void add(long inputTokens, long cachedTokens) {
            this.inputTokens += inputTokens;
            this.cachedTokens += cachedTokens;
        }

        private Tags tags() {
            return tags;
        }

        private double cacheHitRatio() {
            if (inputTokens <= 0L) {
                return 0.0d;
            }
            return Math.min(1.0d, (double) cachedTokens / inputTokens);
        }
    }
}
