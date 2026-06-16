package com.java.bukae.observability.repository;

import com.java.bukae.observability.entity.AiObservabilityEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AiObservabilityEventRepository extends JpaRepository<AiObservabilityEvent, UUID> {
    interface EventCount {
        String getLabel();

        long getCount();
    }

    interface FailureCount {
        String getStage();

        String getFailureCategory();

        long getCount();
    }

    interface CostByPrompt {
        String getPromptName();

        String getModelName();

        BigDecimal getEstimatedCostUsd();
    }

    interface LatencyByPrompt {
        String getPromptName();

        Double getAverageLatencyMs();
    }

    interface TokenByPrompt {
        String getPromptName();

        String getModelName();

        Long getInputTokens();

        Long getOutputTokens();

        Long getCachedTokens();

        Long getThoughtsTokens();

        Long getTotalTokens();

        Long getBillableInputTokens();

        Long getBillableOutputTokens();
    }

    interface LatencyPercentileByPrompt {
        String getPromptName();

        Double getP50LatencyMs();

        Double getP95LatencyMs();
    }

    boolean existsByIdempotencyKey(String idempotencyKey);

    Optional<AiObservabilityEvent> findByIdempotencyKey(String idempotencyKey);

    @Query("""
            select event.eventName as label, count(event) as count
            from AiObservabilityEvent event
            where event.occurredAt >= :since
            group by event.eventName
            """)
    List<EventCount> countByEventNameSince(LocalDateTime since);

    @Query("""
            select case
                       when event.promptName is null or trim(event.promptName) = '' then 'unknown'
                       else event.promptName
                   end as label,
                   count(event) as count
            from AiObservabilityEvent event
            where event.occurredAt >= :since
            group by case
                         when event.promptName is null or trim(event.promptName) = '' then 'unknown'
                         else event.promptName
                     end
            """)
    List<EventCount> countByPromptNameSince(LocalDateTime since);

    @Query("""
            select case
                       when event.modelName is null or trim(event.modelName) = '' then 'unknown'
                       else event.modelName
                   end as label,
                   count(event) as count
            from AiObservabilityEvent event
            where event.occurredAt >= :since
            group by case
                         when event.modelName is null or trim(event.modelName) = '' then 'unknown'
                         else event.modelName
                     end
            """)
    List<EventCount> countByModelNameSince(LocalDateTime since);

    @Query("""
            select case
                       when event.stage is null or trim(event.stage) = '' then 'unknown'
                       else event.stage
                   end as stage,
                   case
                       when event.failureCategory is null or trim(event.failureCategory) = '' then 'unknown'
                       else event.failureCategory
                   end as failureCategory,
                   count(event) as count
            from AiObservabilityEvent event
            where event.occurredAt >= :since
              and (
                  event.failureCategory is not null
                  or lower(event.eventName) like '%fail%'
                  or lower(coalesce(event.validationStatus, '')) in ('fail', 'failed', 'invalid')
              )
            group by case
                         when event.stage is null or trim(event.stage) = '' then 'unknown'
                         else event.stage
                     end,
                     case
                         when event.failureCategory is null or trim(event.failureCategory) = '' then 'unknown'
                         else event.failureCategory
                     end
            """)
    List<FailureCount> countFailuresSince(LocalDateTime since);

    @Query("""
            select case
                       when event.promptName is null or trim(event.promptName) = '' then 'unknown'
                       else event.promptName
                   end as promptName,
                   case
                       when event.modelName is null or trim(event.modelName) = '' then 'unknown'
                       else event.modelName
                   end as modelName,
                   coalesce(sum(event.estimatedCostUsd), 0) as estimatedCostUsd
            from AiObservabilityEvent event
            where event.occurredAt >= :since
            group by case
                         when event.promptName is null or trim(event.promptName) = '' then 'unknown'
                         else event.promptName
                     end,
                     case
                         when event.modelName is null or trim(event.modelName) = '' then 'unknown'
                         else event.modelName
                     end
            """)
    List<CostByPrompt> sumEstimatedCostByPromptSince(LocalDateTime since);

    @Query("""
            select case
                       when event.promptName is null or trim(event.promptName) = '' then 'unknown'
                       else event.promptName
                   end as promptName,
                   avg(event.latencyMs) as averageLatencyMs
            from AiObservabilityEvent event
            where event.occurredAt >= :since
              and event.latencyMs is not null
            group by case
                         when event.promptName is null or trim(event.promptName) = '' then 'unknown'
                         else event.promptName
                     end
            """)
    List<LatencyByPrompt> averageLatencyByPromptSince(LocalDateTime since);

    @Query("""
            select case
                       when event.promptName is null or trim(event.promptName) = '' then 'unknown'
                       else event.promptName
                   end as promptName,
                   case
                       when event.modelName is null or trim(event.modelName) = '' then 'unknown'
                       else event.modelName
                   end as modelName,
                   coalesce(sum(event.inputTokens), 0) as inputTokens,
                   coalesce(sum(event.outputTokens), 0) as outputTokens,
                   coalesce(sum(event.cachedTokens), 0) as cachedTokens,
                   coalesce(sum(event.thoughtsTokens), 0) as thoughtsTokens,
                   coalesce(sum(event.totalTokens), 0) as totalTokens,
                   coalesce(sum(event.billableInputTokens), 0) as billableInputTokens,
                   coalesce(sum(event.billableOutputTokens), 0) as billableOutputTokens
            from AiObservabilityEvent event
            where event.occurredAt >= :since
            group by case
                         when event.promptName is null or trim(event.promptName) = '' then 'unknown'
                         else event.promptName
                     end,
                     case
                         when event.modelName is null or trim(event.modelName) = '' then 'unknown'
                         else event.modelName
                     end
            """)
    List<TokenByPrompt> sumTokensByPromptSince(LocalDateTime since);

    @Query(value = """
            select case
                       when prompt_name is null or btrim(prompt_name) = '' then 'unknown'
                       else prompt_name
                   end as promptName,
                   percentile_cont(0.5) within group (order by latency_ms) as p50LatencyMs,
                   percentile_cont(0.95) within group (order by latency_ms) as p95LatencyMs
            from ai_observability_events
            where occurred_at >= :since
              and latency_ms is not null
            group by case
                         when prompt_name is null or btrim(prompt_name) = '' then 'unknown'
                         else prompt_name
                     end
            """, nativeQuery = true)
    List<LatencyPercentileByPrompt> percentileLatencyByPromptSince(LocalDateTime since);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from AiObservabilityEvent event where event.occurredAt < :cutoff")
    int deleteAllOccurredBefore(LocalDateTime cutoff);
}
