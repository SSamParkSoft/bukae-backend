package com.java.bukae.observability.service;

import com.java.bukae.observability.repository.AiObservabilityEventRepository;
import com.java.bukae.observability.repository.ProductEventRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class ObservabilityMetricsPublisherTest {

    @Mock
    private ProductEventRepository productEventRepository;
    @Mock
    private AiObservabilityEventRepository aiObservabilityEventRepository;

    private SimpleMeterRegistry meterRegistry;
    private ObservabilityMetricsPublisher publisher;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        publisher = new ObservabilityMetricsPublisher(
                productEventRepository,
                aiObservabilityEventRepository,
                meterRegistry
        );
        ReflectionTestUtils.setField(publisher, "metricsEnabled", true);
        ReflectionTestUtils.setField(publisher, "windowMinutes", 60L);
    }

    @Test
    void refreshMetrics_shouldPublishProductAndAiAggregateGauges() {
        given(productEventRepository.countByEventNameSince(any(LocalDateTime.class)))
                .willReturn(List.of(eventCount("project:created", 3L)));
        given(productEventRepository.countByWorkflowStepSince(any(LocalDateTime.class)))
                .willReturn(List.of(eventCount("PLANNING", 2L)));
        given(productEventRepository.countByCategorySince(any(LocalDateTime.class)))
                .willReturn(List.of(eventCount("PRODUCT_PROMOTION", 4L)));
        given(aiObservabilityEventRepository.countByEventNameSince(any(LocalDateTime.class)))
                .willReturn(List.of(aiEventCount("llm:call_complete", 7L)));
        given(aiObservabilityEventRepository.countByPromptNameSince(any(LocalDateTime.class)))
                .willReturn(List.of(aiEventCount("generation_filming_guide_prompt", 5L)));
        given(aiObservabilityEventRepository.countByModelNameSince(any(LocalDateTime.class)))
                .willReturn(List.of(aiEventCount("gemini-3.1-flash-lite", 6L)));
        given(aiObservabilityEventRepository.countFailuresSince(any(LocalDateTime.class)))
                .willReturn(List.of(failureCount("generation", "llm_contract_failed", 1L)));
        given(aiObservabilityEventRepository.sumEstimatedCostByPromptSince(any(LocalDateTime.class)))
                .willReturn(List.of(costByPrompt("generation_filming_guide_prompt", "gemini-3.1-flash-lite", "0.0123")));
        given(aiObservabilityEventRepository.averageLatencyByPromptSince(any(LocalDateTime.class)))
                .willReturn(List.of(latencyByPrompt("generation_filming_guide_prompt", 1234.0)));
        given(aiObservabilityEventRepository.sumTokensByPromptSince(any(LocalDateTime.class)))
                .willReturn(List.of(tokenByPrompt("generation_filming_guide_prompt", "gemini-3.1-flash-lite")));
        given(aiObservabilityEventRepository.percentileLatencyByPromptSince(any(LocalDateTime.class)))
                .willReturn(List.of(latencyPercentileByPrompt("generation_filming_guide_prompt", 900.0, 1800.0)));

        publisher.refreshMetrics();

        assertThat(meterRegistry.get("bukae_product_events_window_total")
                .tag("event_name", "project:created")
                .gauge()
                .value()).isEqualTo(3.0d);
        assertThat(meterRegistry.get("bukae_ai_events_by_prompt_window_total")
                .tag("prompt_name", "generation_filming_guide_prompt")
                .gauge()
                .value()).isEqualTo(5.0d);
        assertThat(meterRegistry.get("bukae_ai_failures_window_total")
                .tag("stage", "generation")
                .tag("failure_category", "llm_contract_failed")
                .gauge()
                .value()).isEqualTo(1.0d);
        assertThat(meterRegistry.get("bukae_ai_estimated_cost_usd_window_total")
                .tag("prompt_name", "generation_filming_guide_prompt")
                .tag("model_name", "gemini-3.1-flash-lite")
                .gauge()
                .value()).isEqualTo(0.0123d);
        assertThat(meterRegistry.get("bukae_ai_tokens_window_total")
                .tag("prompt_name", "generation_filming_guide_prompt")
                .tag("model_name", "gemini-3.1-flash-lite")
                .tag("token_type", "cached")
                .gauge()
                .value()).isEqualTo(250.0d);
        assertThat(meterRegistry.get("bukae_ai_cache_hit_ratio_window")
                .tag("prompt_name", "generation_filming_guide_prompt")
                .tag("model_name", "gemini-3.1-flash-lite")
                .gauge()
                .value()).isEqualTo(0.25d);
        assertThat(meterRegistry.get("bukae_ai_latency_ms_percentile_window")
                .tag("prompt_name", "generation_filming_guide_prompt")
                .tag("quantile", "0.95")
                .gauge()
                .value()).isEqualTo(1800.0d);
    }

    @Test
    void refreshMetrics_shouldSkipRepositoryCallsWhenDisabled() {
        ReflectionTestUtils.setField(publisher, "metricsEnabled", false);

        publisher.refreshMetrics();

        verifyNoInteractions(productEventRepository, aiObservabilityEventRepository);
    }

    @Test
    void refreshMetrics_shouldMergeRowsThatNormalizeToSamePrometheusLabel() {
        givenEmptyRepositoryMetrics();
        given(aiObservabilityEventRepository.countByPromptNameSince(any(LocalDateTime.class)))
                .willReturn(List.of(
                        aiEventCount("Prompt Name", 1L),
                        aiEventCount("prompt_name", 2L)
                ));
        given(aiObservabilityEventRepository.sumTokensByPromptSince(any(LocalDateTime.class)))
                .willReturn(List.of(
                        tokenByPrompt("Prompt Name", "gemini-3.1-flash-lite", 1000L, 250L),
                        tokenByPrompt("prompt_name", "gemini-3.1-flash-lite", 2000L, 750L)
                ));

        publisher.refreshMetrics();

        assertThat(meterRegistry.get("bukae_ai_events_by_prompt_window_total")
                .tag("prompt_name", "prompt_name")
                .gauge()
                .value()).isEqualTo(3.0d);
        assertThat(meterRegistry.get("bukae_ai_tokens_window_total")
                .tag("prompt_name", "prompt_name")
                .tag("model_name", "gemini-3.1-flash-lite")
                .tag("token_type", "input")
                .gauge()
                .value()).isEqualTo(3000.0d);
        assertThat(meterRegistry.get("bukae_ai_cache_hit_ratio_window")
                .tag("prompt_name", "prompt_name")
                .tag("model_name", "gemini-3.1-flash-lite")
                .gauge()
                .value()).isEqualTo(1000.0d / 3000.0d);
    }

    private void givenEmptyRepositoryMetrics() {
        given(productEventRepository.countByEventNameSince(any(LocalDateTime.class))).willReturn(List.of());
        given(productEventRepository.countByWorkflowStepSince(any(LocalDateTime.class))).willReturn(List.of());
        given(productEventRepository.countByCategorySince(any(LocalDateTime.class))).willReturn(List.of());
        given(aiObservabilityEventRepository.countByEventNameSince(any(LocalDateTime.class))).willReturn(List.of());
        given(aiObservabilityEventRepository.countByModelNameSince(any(LocalDateTime.class))).willReturn(List.of());
        given(aiObservabilityEventRepository.countFailuresSince(any(LocalDateTime.class))).willReturn(List.of());
        given(aiObservabilityEventRepository.sumEstimatedCostByPromptSince(any(LocalDateTime.class))).willReturn(List.of());
        given(aiObservabilityEventRepository.averageLatencyByPromptSince(any(LocalDateTime.class))).willReturn(List.of());
        given(aiObservabilityEventRepository.percentileLatencyByPromptSince(any(LocalDateTime.class))).willReturn(List.of());
    }

    private ProductEventRepository.EventCount eventCount(String label, long count) {
        return new ProductEventRepository.EventCount() {
            @Override
            public String getLabel() {
                return label;
            }

            @Override
            public long getCount() {
                return count;
            }
        };
    }

    private AiObservabilityEventRepository.EventCount aiEventCount(String label, long count) {
        return new AiObservabilityEventRepository.EventCount() {
            @Override
            public String getLabel() {
                return label;
            }

            @Override
            public long getCount() {
                return count;
            }
        };
    }

    private AiObservabilityEventRepository.FailureCount failureCount(String stage, String category, long count) {
        return new AiObservabilityEventRepository.FailureCount() {
            @Override
            public String getStage() {
                return stage;
            }

            @Override
            public String getFailureCategory() {
                return category;
            }

            @Override
            public long getCount() {
                return count;
            }
        };
    }

    private AiObservabilityEventRepository.CostByPrompt costByPrompt(
            String promptName,
            String modelName,
            String cost
    ) {
        return new AiObservabilityEventRepository.CostByPrompt() {
            @Override
            public String getPromptName() {
                return promptName;
            }

            @Override
            public String getModelName() {
                return modelName;
            }

            @Override
            public BigDecimal getEstimatedCostUsd() {
                return new BigDecimal(cost);
            }
        };
    }

    private AiObservabilityEventRepository.LatencyByPrompt latencyByPrompt(String promptName, double latencyMs) {
        return new AiObservabilityEventRepository.LatencyByPrompt() {
            @Override
            public String getPromptName() {
                return promptName;
            }

            @Override
            public Double getAverageLatencyMs() {
                return latencyMs;
            }
        };
    }

    private AiObservabilityEventRepository.TokenByPrompt tokenByPrompt(String promptName, String modelName) {
        return tokenByPrompt(promptName, modelName, 1000L, 250L);
    }

    private AiObservabilityEventRepository.TokenByPrompt tokenByPrompt(
            String promptName,
            String modelName,
            long inputTokens,
            long cachedTokens
    ) {
        return new AiObservabilityEventRepository.TokenByPrompt() {
            @Override
            public String getPromptName() {
                return promptName;
            }

            @Override
            public String getModelName() {
                return modelName;
            }

            @Override
            public Long getInputTokens() {
                return inputTokens;
            }

            @Override
            public Long getOutputTokens() {
                return 500L;
            }

            @Override
            public Long getCachedTokens() {
                return cachedTokens;
            }

            @Override
            public Long getThoughtsTokens() {
                return 120L;
            }

            @Override
            public Long getTotalTokens() {
                return inputTokens + 500L + 120L;
            }

            @Override
            public Long getBillableInputTokens() {
                return Math.max(0L, inputTokens - cachedTokens);
            }

            @Override
            public Long getBillableOutputTokens() {
                return 500L;
            }
        };
    }

    private AiObservabilityEventRepository.LatencyPercentileByPrompt latencyPercentileByPrompt(
            String promptName,
            double p50LatencyMs,
            double p95LatencyMs
    ) {
        return new AiObservabilityEventRepository.LatencyPercentileByPrompt() {
            @Override
            public String getPromptName() {
                return promptName;
            }

            @Override
            public Double getP50LatencyMs() {
                return p50LatencyMs;
            }

            @Override
            public Double getP95LatencyMs() {
                return p95LatencyMs;
            }
        };
    }
}
