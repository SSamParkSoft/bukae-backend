package com.java.bukae.project.service;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.dto.ProjectHistorySort;
import com.java.bukae.project.dto.response.CombinedHistoryItemResponse;
import com.java.bukae.project.dto.response.CombinedHistoryPageResponse;
import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.repository.CombinedHistoryRowProjection;
import com.java.bukae.project.repository.ProjectRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class HistoryService {

    private final ProjectRepository projectRepository;
    private final ProjectRetentionFeatureGate projectRetentionFeatureGate;
    private final ProjectHistoryItemMapper projectHistoryItemMapper;
    private final Clock applicationClock;

    public HistoryService(
            ProjectRepository projectRepository,
            ProjectRetentionFeatureGate projectRetentionFeatureGate,
            ProjectHistoryItemMapper projectHistoryItemMapper,
            Clock applicationClock
    ) {
        this.projectRepository = projectRepository;
        this.projectRetentionFeatureGate = projectRetentionFeatureGate;
        this.projectHistoryItemMapper = projectHistoryItemMapper;
        this.applicationClock = applicationClock;
    }

    @Transactional(readOnly = true)
    public CombinedHistoryPageResponse getHistory(
            UUID userId,
            ProjectHistoryPlatform platform,
            ProjectHistorySort sort,
            int page,
            int size
    ) {
        int normalizedPage = Math.max(0, page);
        int normalizedSize = Math.min(20, Math.max(1, size));
        ProjectHistorySort normalizedSort = sort == null ? ProjectHistorySort.NEWEST : sort;
        Page<CombinedHistoryRowProjection> result = projectRepository.findCombinedHistory(
                userId,
                platform != null ? platform.name() : null,
                normalizedSort.name(),
                projectRetentionFeatureGate.enforcementEnabled(),
                now(),
                PageRequest.of(normalizedPage, normalizedSize)
        );

        Map<UUID, Project> projectsById = projectRepository.findAllById(
                        result.getContent().stream()
                                .map(CombinedHistoryRowProjection::getProjectId)
                                .filter(Objects::nonNull)
                                .toList()
                ).stream()
                .collect(Collectors.toMap(Project::getProjectId, Function.identity()));

        List<CombinedHistoryItemResponse> items = result.getContent().stream()
                .map(row -> toItem(row, projectsById))
                .toList();
        return new CombinedHistoryPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.hasPrevious(),
                result.hasNext()
        );
    }

    private CombinedHistoryItemResponse toItem(
            CombinedHistoryRowProjection row,
            Map<UUID, Project> projectsById
    ) {
        CombinedHistoryItemResponse.ItemType itemType = CombinedHistoryItemResponse.ItemType.valueOf(row.getItemType());
        if (itemType == CombinedHistoryItemResponse.ItemType.PROJECT) {
            Project project = projectsById.get(row.getProjectId());
            if (project == null) {
                throw new IllegalStateException("combined history project projection is missing its project row");
            }
            ProjectHistoryItemResponse projectItem = projectHistoryItemMapper.toResponse(project);
            if (projectItem.generationRequestId() == null) {
                throw new IllegalStateException("combined history project requires generationRequestId");
            }
            return new CombinedHistoryItemResponse(
                    itemType,
                    row.getItemId(),
                    "COMPLETED",
                    row.getOccurredAt(),
                    projectItem,
                    null
            );
        }

        ReferenceAnalysisStatus status = ReferenceAnalysisStatus.valueOf(row.getReferenceStatus());
        ReferenceFailure failure = row.getReferenceFailure() == null
                ? null
                : ReferenceFailure.valueOf(row.getReferenceFailure());
        List<UUID> categoryIds = row.getCategoryIds() == null
                ? List.of()
                : Arrays.stream(row.getCategoryIds()).filter(Objects::nonNull).distinct().sorted().toList();
        CombinedHistoryItemResponse.ReferenceHistory reference = new CombinedHistoryItemResponse.ReferenceHistory(
                row.getReferenceAnalysisId(),
                row.getSourceId(),
                row.getReferenceTitle(),
                row.getReferencePlatform(),
                row.getReferencePlatformVideoId(),
                status,
                failure,
                row.getReferenceCreatedAt(),
                row.getReferenceUpdatedAt(),
                categoryIds
        );
        return new CombinedHistoryItemResponse(
                itemType,
                row.getItemId(),
                status.name(),
                row.getOccurredAt(),
                null,
                reference
        );
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }
}
