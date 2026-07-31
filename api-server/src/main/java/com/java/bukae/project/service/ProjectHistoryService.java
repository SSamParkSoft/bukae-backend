package com.java.bukae.project.service;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.dto.ProjectHistorySort;
import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.dto.response.ProjectHistoryPageResponse;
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

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class ProjectHistoryService {

    private final ProjectHistoryQueryRepository projectHistoryQueryRepository;
    private final ProjectRetentionFeatureGate projectRetentionFeatureGate;
    private final Clock applicationClock;
    private final ProjectHistoryItemMapper projectHistoryItemMapper;

    @Autowired
    public ProjectHistoryService(
            ProjectHistoryQueryRepository projectHistoryQueryRepository,
            GenerationViewRepository generationViewRepository,
            GeneratedArtifactRepository generatedArtifactRepository,
            ProjectStorageAssetService projectStorageAssetService,
            ProjectRetentionFeatureGate projectRetentionFeatureGate,
            Clock applicationClock,
            ProjectHistoryItemMapper projectHistoryItemMapper
    ) {
        this.projectHistoryQueryRepository = projectHistoryQueryRepository;
        this.projectRetentionFeatureGate = projectRetentionFeatureGate;
        this.applicationClock = applicationClock;
        this.projectHistoryItemMapper = projectHistoryItemMapper;
    }

    public ProjectHistoryService(
            ProjectHistoryQueryRepository projectHistoryQueryRepository,
            GenerationViewRepository generationViewRepository,
            GeneratedArtifactRepository generatedArtifactRepository,
            ProjectStorageAssetService projectStorageAssetService,
            ProjectRetentionFeatureGate projectRetentionFeatureGate,
            Clock applicationClock
    ) {
        this(
                projectHistoryQueryRepository,
                generationViewRepository,
                generatedArtifactRepository,
                projectStorageAssetService,
                projectRetentionFeatureGate,
                applicationClock,
                new ProjectHistoryItemMapper(
                        generationViewRepository,
                        generatedArtifactRepository,
                        projectStorageAssetService,
                        applicationClock
                )
        );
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
                .map(projectHistoryItemMapper::toResponse)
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

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }
}
