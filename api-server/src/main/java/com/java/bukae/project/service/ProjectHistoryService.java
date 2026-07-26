package com.java.bukae.project.service;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.dto.ProjectHistorySort;
import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.dto.response.ProjectHistoryPageResponse;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.GeneratedArtifact;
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

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class ProjectHistoryService {

    private final ProjectHistoryQueryRepository projectHistoryQueryRepository;
    private final GenerationViewRepository generationViewRepository;
    private final GeneratedArtifactRepository generatedArtifactRepository;
    private final ProjectStorageAssetService projectStorageAssetService;
    private final ProjectRetentionFeatureGate projectRetentionFeatureGate;
    private final Clock applicationClock;

    @Autowired
    public ProjectHistoryService(
            ProjectHistoryQueryRepository projectHistoryQueryRepository,
            GenerationViewRepository generationViewRepository,
            GeneratedArtifactRepository generatedArtifactRepository,
            ProjectStorageAssetService projectStorageAssetService,
            ProjectRetentionFeatureGate projectRetentionFeatureGate,
            Clock applicationClock
    ) {
        this.projectHistoryQueryRepository = projectHistoryQueryRepository;
        this.generationViewRepository = generationViewRepository;
        this.generatedArtifactRepository = generatedArtifactRepository;
        this.projectStorageAssetService = projectStorageAssetService;
        this.projectRetentionFeatureGate = projectRetentionFeatureGate;
        this.applicationClock = applicationClock;
    }

    public ProjectHistoryService(
            ProjectHistoryQueryRepository projectHistoryQueryRepository,
            GenerationViewRepository generationViewRepository,
            com.java.bukae.project.repository.GeneratedArtifactRepository ignoredGeneratedArtifactRepository,
            BenchmarkAnalysisRepository ignoredAnalysisRepository,
            BenchmarkSubmissionRepository ignoredSubmissionRepository,
            ReferenceCaptureUrlHydrator ignoredReferenceCaptureUrlHydrator,
            ProjectStorageAssetService projectStorageAssetService,
            ProjectRetentionFeatureGate projectRetentionFeatureGate,
            Clock applicationClock
    ) {
        this(projectHistoryQueryRepository, generationViewRepository, ignoredGeneratedArtifactRepository,
                projectStorageAssetService,
                projectRetentionFeatureGate, applicationClock);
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
        Double durationSeconds = generationRequestId != null
                ? extractRootSceneDurationSeconds(project.getProjectId(), generationRequestId)
                : null;
        String thumbnailUrl = project.getRetentionDisplayThumbnailStorageKey() != null
                ? projectStorageAssetService.createSignedProjectAssetUrl(
                project.getUserId(),
                project.getProjectId(),
                project.getRetentionDisplayThumbnailStorageKey())
                : null;

        return new ProjectHistoryItemResponse(
                project.getProjectId(),
                project.getTitle(),
                project.getBenchmarkUrl(),
                StringUtils.hasText(thumbnailUrl) ? thumbnailUrl : null,
                project.getRetentionDisplayMainText(),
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

    private Double extractRootSceneDurationSeconds(UUID projectId, UUID generationRequestId) {
        Optional<Map<String, Object>> guideContent = generatedArtifactRepository
                .findByGenerationRequestIdAndProjectIdAndArtifactType(
                        generationRequestId,
                        projectId,
                        com.java.bukae.project.entity.GeneratedArtifactType.GUIDE_JSON
                )
                .map(GeneratedArtifact::getMetadata)
                .map(metadata -> metadata.get("content"))
                .filter(Map.class::isInstance)
                .map(Map.class::cast);
        if (guideContent.isEmpty() || !(guideContent.get().get("scenes") instanceof List<?> scenes)) {
            return null;
        }
        double total = 0;
        for (Object sceneValue : scenes) {
            if (!(sceneValue instanceof Map<?, ?> scene)) {
                continue;
            }
            Object durationValue = scene.get("duration_sec");
            if (!(durationValue instanceof Number duration) || duration.doubleValue() <= 0) {
                continue;
            }
            total += duration.doubleValue();
        }
        return total > 0 ? total : null;
    }
}
