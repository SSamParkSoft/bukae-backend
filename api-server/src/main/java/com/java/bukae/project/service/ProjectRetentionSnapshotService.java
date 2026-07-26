package com.java.bukae.project.service;

import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.entity.ProjectRetentionPlan;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@Slf4j
public class ProjectRetentionSnapshotService {

    private static final Set<ProductCode> PRO_PRODUCTS =
            EnumSet.of(ProductCode.PRO_MONTHLY, ProductCode.PRO_SIX_MONTH);

    private final BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final ProjectStorageAssetService projectStorageAssetService;
    private final MeterRegistry meterRegistry;

    @Autowired
    public ProjectRetentionSnapshotService(
            BenchmarkAnalysisRepository benchmarkAnalysisRepository,
            SubscriptionRepository subscriptionRepository,
            ProjectStorageAssetService projectStorageAssetService,
            MeterRegistry meterRegistry
    ) {
        this.benchmarkAnalysisRepository = benchmarkAnalysisRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.projectStorageAssetService = projectStorageAssetService;
        this.meterRegistry = meterRegistry;
    }

    public ProjectRetentionSnapshotService(
            SubscriptionRepository subscriptionRepository,
            MeterRegistry meterRegistry
    ) {
        this(null, subscriptionRepository, null, meterRegistry);
    }

    public ProjectRetentionSnapshotService(
            BenchmarkAnalysisRepository benchmarkAnalysisRepository,
            BenchmarkSubmissionRepository ignoredSubmissionRepository,
            SubscriptionRepository subscriptionRepository
    ) {
        this(benchmarkAnalysisRepository, subscriptionRepository, null, new SimpleMeterRegistry());
    }

    @Transactional
    public void captureOnProjectCompletion(Project project, GenerationRequest generationRequest) {
        UUID sourceGenerationRequestId = generationRequest.getGenerationRequestId();
        ProjectPlatformType platformType = generationRequest.getPlatformType();
        LocalDateTime completedAt = generationRequest.getCompletedAt();
        if (sourceGenerationRequestId == null) {
            throw new IllegalStateException("완료 generation source가 없습니다.");
        }
        if (platformType == null) {
            meterRegistry.counter("bukae.project.retention.generation_platform_missing").increment();
            log.warn("generation platform 누락으로 retention ACTIVE snapshot을 만들지 않습니다: project_id={} generation_request_id={}",
                    project.getProjectId(), sourceGenerationRequestId);
            return;
        }
        if (project.getPlatformType() == null || project.getPlatformType() != platformType) {
            throw new IllegalStateException("완료 generation platform이 project snapshot과 일치하지 않습니다.");
        }
        if (completedAt == null) {
            throw new IllegalStateException("완료 generation completedAt이 없습니다.");
        }

        ProjectRetentionPlan plan = subscriptionRepository
                .existsByUserIdAndProductCodeInAndServiceStartAtLessThanEqualAndServiceEndAtGreaterThan(
                        project.getUserId(), PRO_PRODUCTS, completedAt, completedAt)
                ? ProjectRetentionPlan.PRO
                : ProjectRetentionPlan.BETA;
        project.captureRetentionSnapshot(
                sourceGenerationRequestId,
                platformType,
                generationRequest.getBenchmarkAnalysisId(),
                plan,
                completedAt,
                completedAt.plusDays(plan.getRetentionDays())
        );
        captureDisplaySnapshot(project, generationRequest);
    }

    private void captureDisplaySnapshot(Project project, GenerationRequest generationRequest) {
        if (benchmarkAnalysisRepository == null || projectStorageAssetService == null) {
            return;
        }
        UUID analysisId = generationRequest.getBenchmarkAnalysisId();
        if (analysisId == null) {
            meterRegistry.counter("bukae.project.retention.display.analysis_missing").increment();
            return;
        }
        BenchmarkAnalysis analysis = benchmarkAnalysisRepository
                .findByBenchmarkAnalysisIdAndProjectId(analysisId, project.getProjectId())
                .orElse(null);
        if (analysis == null || analysis.getCompletedAt() == null) {
            meterRegistry.counter("bukae.project.retention.display.analysis_unavailable").increment();
            return;
        }

        Map<String, Object> rawPayload = analysis.getAnalysisRawPayload();
        Map<String, Object> normalizedTabs = mapValue(rawPayload, "normalized_analysis_tabs");
        Map<String, Object> thumbnail = mapValue(normalizedTabs, "thumbnail");
        String mainText = normalizeMainText(thumbnail.get("mainText"));
        String thumbnailStorageKey = resolveThumbnailStorageKey(
                rawPayload,
                normalizedTabs,
                project.getUserId(),
                project.getProjectId()
        );
        project.captureRetentionDisplaySnapshot(mainText, thumbnailStorageKey);
    }

    private String resolveThumbnailStorageKey(
            Map<String, Object> rawPayload,
            Map<String, Object> normalizedTabs,
            UUID userId,
            UUID projectId
    ) {
        Map<String, Object> source = mapValue(normalizedTabs, "source");
        Map<String, Object> metadata = mapValue(source, "metadata");
        Map<String, Object> benchmarkAssets = mapValue(rawPayload, "benchmark_assets");
        Map<String, Object> benchmarkThumbnail = mapValue(benchmarkAssets, "thumbnail");
        Set<String> candidates = new LinkedHashSet<>();
        addCandidate(candidates, mapValue(normalizedTabs, "thumbnail").get("storageKey"));
        addCandidate(candidates, mapValue(normalizedTabs, "thumbnail").get("storage_key"));
        addCandidate(candidates, metadata.get("thumbnail_storage_key"));
        addCandidate(candidates, benchmarkThumbnail.get("storageKey"));
        addCandidate(candidates, benchmarkThumbnail.get("storage_key"));
        if (candidates.size() != 1) {
            if (candidates.size() > 1) {
                meterRegistry.counter("bukae.project.retention.display.thumbnail_ambiguous").increment();
            }
            return null;
        }

        String candidate = candidates.iterator().next();
        try {
            return projectStorageAssetService.isProjectScopedObjectPresent(userId, projectId, candidate)
                    ? candidate
                    : null;
        } catch (RuntimeException exception) {
            meterRegistry.counter("bukae.project.retention.display.thumbnail_unavailable").increment();
            return null;
        }
    }

    private void addCandidate(Set<String> candidates, Object value) {
        if (value != null && !value.toString().trim().isEmpty()) {
            candidates.add(value.toString().trim());
        }
    }

    private String normalizeMainText(Object value) {
        if (value == null) {
            return null;
        }
        String normalized = value.toString().trim().replaceAll("\\s+", " ");
        return normalized.isEmpty() ? null : normalized;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapValue(Map<String, Object> source, String key) {
        if (source == null || !(source.get(key) instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        return (Map<String, Object>) raw;
    }
}
