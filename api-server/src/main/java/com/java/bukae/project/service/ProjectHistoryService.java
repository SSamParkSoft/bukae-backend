package com.java.bukae.project.service;

import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.dto.response.ProjectHistoryPageResponse;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.dto.ProjectHistorySort;
import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.GeneratedArtifactRepository;
import com.java.bukae.project.repository.GenerationViewRepository;
import com.java.bukae.project.repository.ProjectHistoryQueryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import com.java.bukae.config.ApplicationClockConfig;

@Service
@Transactional(readOnly = true)
public class ProjectHistoryService {

    private final ProjectHistoryQueryRepository projectHistoryQueryRepository;
    private final GenerationViewRepository generationViewRepository;
    private final GeneratedArtifactRepository generatedArtifactRepository;
    private final ReferenceCaptureUrlHydrator referenceCaptureUrlHydrator;
    private final ProjectRetentionFeatureGate projectRetentionFeatureGate;
    private final Clock applicationClock;

    @Autowired
    public ProjectHistoryService(
            ProjectHistoryQueryRepository projectHistoryQueryRepository,
            GenerationViewRepository generationViewRepository,
            GeneratedArtifactRepository generatedArtifactRepository,
            ReferenceCaptureUrlHydrator referenceCaptureUrlHydrator,
            ProjectRetentionFeatureGate projectRetentionFeatureGate,
            Clock applicationClock
    ) {
        this.projectHistoryQueryRepository = projectHistoryQueryRepository;
        this.generationViewRepository = generationViewRepository;
        this.generatedArtifactRepository = generatedArtifactRepository;
        this.referenceCaptureUrlHydrator = referenceCaptureUrlHydrator;
        this.projectRetentionFeatureGate = projectRetentionFeatureGate;
        this.applicationClock = applicationClock;
    }

    public ProjectHistoryService(
            ProjectHistoryQueryRepository projectHistoryQueryRepository,
            GenerationViewRepository generationViewRepository,
            GeneratedArtifactRepository generatedArtifactRepository,
            BenchmarkAnalysisRepository ignoredAnalysisRepository,
            BenchmarkSubmissionRepository ignoredSubmissionRepository,
            ReferenceCaptureUrlHydrator referenceCaptureUrlHydrator,
            ProjectStorageAssetService ignoredStorageAssetService,
            ProjectRetentionFeatureGate projectRetentionFeatureGate,
            Clock applicationClock
    ) {
        this(projectHistoryQueryRepository, generationViewRepository, generatedArtifactRepository,
                referenceCaptureUrlHydrator, projectRetentionFeatureGate, applicationClock);
    }

    public ProjectHistoryPageResponse getCompletedHistory(UUID userId, int page, int size) {
        return getCompletedHistory(userId, null, ProjectHistorySort.NEWEST, page, size);
    }

    public ProjectHistoryPageResponse getCompletedHistory(
            UUID userId,
            ProjectHistoryPlatform platform,
            ProjectHistorySort sort,
            int page,
            int size
    ) {
        int normalizedPage = Math.max(0, page);
        int normalizedSize = Math.min(20, Math.max(1, size));
        ProjectHistorySort normalizedSort = sort == null ? ProjectHistorySort.NEWEST : sort;
        Page<Project> projectPage = projectHistoryQueryRepository.findCompletedHistory(
                userId,
                platform != null ? platform.name() : null,
                normalizedSort.name(),
                projectRetentionFeatureGate.enforcementEnabled(),
                now(),
                PageRequest.of(normalizedPage, normalizedSize)
        );
        List<ProjectHistoryItemResponse> items = projectPage.getContent()
                .stream()
                .map(this::toHistoryItem)
                .toList();
        return new ProjectHistoryPageResponse(
                items,
                projectPage.getNumber(),
                projectPage.getSize(),
                projectPage.getTotalElements(),
                projectPage.getTotalPages(),
                projectPage.hasPrevious(),
                projectPage.hasNext()
        );
    }

    private ProjectHistoryItemResponse toHistoryItem(Project project) {
        GenerationView generationView = generationViewRepository.findById(project.getProjectId()).orElse(null);
        UUID generationRequestId = project.getRetentionSourceGenerationRequestId();
        Map<String, Object> guidePreview = generationRequestId != null
                ? extractGuidePreview(project.getProjectId(), generationRequestId)
                : Map.of();
        Double durationSeconds = totalSceneDurationSeconds(guidePreview);

        return new ProjectHistoryItemResponse(
                project.getProjectId(),
                project.getTitle(),
                project.getBenchmarkUrl(),
                extractReferenceCaptureThumbnailUrl(guidePreview),
                project.getTitle(),
                durationSeconds,
                generationRequestId,
                generationView != null && generationView.getGenerationStatus() != null
                        ? generationView.getGenerationStatus().name()
                        : null,
                project.getCreatedAt(),
                project.getUpdatedAt(),
                project.getRetentionPlatformType() != null ? project.getRetentionPlatformType().name() : null,
                project.getRetentionStartedAt(),
                project.getRetentionPlan() != null ? project.getRetentionPlan().name() : null,
                project.getRetentionExpiresAt(),
                project.getRetentionStatus() == com.java.bukae.project.entity.ProjectRetentionStatus.ACTIVE
                        ? remainingDays(project.getRetentionExpiresAt())
                        : null,
                project.getRetentionStatus() != null ? project.getRetentionStatus().name() : null
        );
    }

    private int remainingDays(LocalDateTime expiresAt) {
        if (expiresAt == null) {
            return 1;
        }
        LocalDateTime current = now();
        long nanos = Duration.between(current, expiresAt).toNanos();
        if (nanos <= 0) {
            return 1;
        }
        long dayNanos = ChronoUnit.DAYS.getDuration().toNanos();
        return Math.max(1, Math.toIntExact((nanos + dayNanos - 1) / dayNanos));
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    private Map<String, Object> extractGuidePreview(UUID projectId, UUID generationRequestId) {
        return generatedArtifactRepository.findByGenerationRequestIdAndProjectIdAndArtifactType(
                        generationRequestId,
                        projectId,
                        GeneratedArtifactType.GUIDE_JSON
                )
                .map(GeneratedArtifact::getMetadata)
                .map(metadata -> metadata.get("content"))
                .filter(Map.class::isInstance)
                .map(Map.class::cast)
                .map(this::copyStringKeyMap)
                .map(content -> referenceCaptureUrlHydrator.hydrateReferenceCaptureUrls(
                        content,
                        projectId,
                        generationRequestId
                ))
                .orElse(Map.of());
    }

    private String extractReferenceCaptureThumbnailUrl(Map<String, Object> guidePreview) {
        Map<String, Object> firstCapture = firstReferenceCapture(guidePreview);
        return firstNonBlank(
                stringValue(firstCapture.get("image_url")),
                stringValue(firstCapture.get("imageUrl")),
                stringValue(firstCapture.get("public_url")),
                stringValue(firstCapture.get("publicUrl"))
        );
    }

    private Double totalSceneDurationSeconds(Map<String, Object> guidePreview) {
        Object scenesValue = guidePreview.get("scenes");
        if (!(scenesValue instanceof List<?> scenes)) {
            return null;
        }
        double total = 0;
        for (Object sceneValue : scenes) {
            if (!(sceneValue instanceof Map<?, ?> scene)) {
                continue;
            }
            Double duration = doubleValue(firstNonBlank(
                    stringValue(scene.get("duration_sec")),
                    stringValue(scene.get("durationSec"))
            ));
            if (duration != null && duration > 0) {
                total += duration;
            }
        }
        return total > 0 ? total : null;
    }

    private Map<String, Object> firstScene(Map<String, Object> guidePreview) {
        Object scenesValue = guidePreview.get("scenes");
        if (scenesValue instanceof List<?> scenes) {
            for (Object sceneValue : scenes) {
                if (sceneValue instanceof Map<?, ?> scene) {
                    return copyStringKeyMap(scene);
                }
            }
        }
        return Map.of();
    }

    private Map<String, Object> firstReferenceCapture(Map<String, Object> guidePreview) {
        for (Object sceneValue : listValue(guidePreview.get("scenes"))) {
            if (!(sceneValue instanceof Map<?, ?> scene)) {
                continue;
            }
            for (Object captureValue : listValue(scene.get("reference_captures"))) {
                if (captureValue instanceof Map<?, ?> capture) {
                    return copyStringKeyMap(capture);
                }
            }
        }
        return Map.of();
    }

    private List<?> listValue(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private Map<String, Object> copyStringKeyMap(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() != null) {
                result.put(entry.getKey().toString(), entry.getValue());
            }
        }
        return result;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private String stringValue(Object value) {
        return value != null ? value.toString().trim() : "";
    }

    private Double doubleValue(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
