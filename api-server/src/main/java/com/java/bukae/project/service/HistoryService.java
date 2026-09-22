package com.java.bukae.project.service;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.dto.ProjectHistorySort;
import com.java.bukae.project.dto.response.CombinedHistoryItemResponse;
import com.java.bukae.project.dto.response.CombinedHistoryPageResponse;
import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.entity.HistoryItemType;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.repository.CombinedHistoryRowProjection;
import com.java.bukae.project.repository.ProjectRepository;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final ReferenceThumbnailStorageService referenceThumbnailStorageService;
    private final CommonReferenceThumbnailAssembler commonReferenceThumbnailAssembler;

    @Autowired
    public HistoryService(
            ProjectRepository projectRepository,
            ProjectRetentionFeatureGate projectRetentionFeatureGate,
            ProjectHistoryItemMapper projectHistoryItemMapper,
            Clock applicationClock,
            ReferenceThumbnailStorageService referenceThumbnailStorageService,
            CommonReferenceThumbnailAssembler commonReferenceThumbnailAssembler
    ) {
        this.projectRepository = projectRepository;
        this.projectRetentionFeatureGate = projectRetentionFeatureGate;
        this.projectHistoryItemMapper = projectHistoryItemMapper;
        this.applicationClock = applicationClock;
        this.referenceThumbnailStorageService = referenceThumbnailStorageService;
        this.commonReferenceThumbnailAssembler = commonReferenceThumbnailAssembler;
    }

    // Kept for focused unit tests and small callers that do not need media signing.
    public HistoryService(
            ProjectRepository projectRepository,
            ProjectRetentionFeatureGate projectRetentionFeatureGate,
            ProjectHistoryItemMapper projectHistoryItemMapper,
            Clock applicationClock
    ) {
        this(projectRepository, projectRetentionFeatureGate, projectHistoryItemMapper, applicationClock, null, null);
    }

    @Transactional(readOnly = true)
    public CombinedHistoryPageResponse getHistory(
            UUID userId,
            ProjectHistoryPlatform platform,
            ProjectHistorySort sort,
            int page,
            int size
    ) {
        return getHistory(userId, platform, sort, null, null, false, page, size);
    }

    @Transactional(readOnly = true)
    public CombinedHistoryPageResponse getHistory(
            UUID userId,
            ProjectHistoryPlatform platform,
            ProjectHistorySort sort,
            UUID categoryId,
            int page,
            int size
    ) {
        return getHistory(userId, platform, sort, categoryId, null, false, page, size);
    }

    @Transactional(readOnly = true)
    public CombinedHistoryPageResponse getHistory(
            UUID userId,
            ProjectHistoryPlatform platform,
            ProjectHistorySort sort,
            UUID categoryId,
            HistoryItemType itemType,
            int page,
            int size
    ) {
        return getHistory(userId, platform, sort, categoryId, itemType, false, page, size);
    }

    @Transactional(readOnly = true)
    public CombinedHistoryPageResponse getHistory(
            UUID userId,
            ProjectHistoryPlatform platform,
            ProjectHistorySort sort,
            UUID categoryId,
            HistoryItemType itemType,
            boolean includeMetadata,
            int page,
            int size
    ) {
        int normalizedPage = Math.max(0, page);
        int normalizedSize = Math.min(20, Math.max(1, size));
        ProjectHistorySort normalizedSort = sort == null ? ProjectHistorySort.NEWEST : sort;
        PageRequest pageRequest = PageRequest.of(normalizedPage, normalizedSize);
        Page<CombinedHistoryRowProjection> result = projectRepository.findCombinedHistory(
                userId,
                platform != null ? platform.name() : null,
                normalizedSort.name(),
                categoryId,
                itemType != null ? itemType.name() : null,
                projectRetentionFeatureGate.enforcementEnabled(),
                now(),
                pageRequest);

        Map<UUID, Project> projectsById = projectRepository.findAllById(
                        result.getContent().stream()
                                .map(CombinedHistoryRowProjection::getProjectId)
                                .filter(Objects::nonNull)
                                .toList()
                ).stream()
                .collect(Collectors.toMap(Project::getProjectId, Function.identity()));

        Map<UUID, List<UUID>> presentationSourceIdsByCommonId = result.getContent().stream()
                .filter(row -> "COMMON".equals(row.getItemType()))
                .filter(row -> CommonReferenceAnalysisStatus.COMPLETED.name().equals(row.getCommonStatus())
                        || (com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1
                                .equals(row.getCommonContractVersion())
                        && (CommonReferenceAnalysisStatus.QUEUED.name().equals(row.getCommonStatus())
                        || CommonReferenceAnalysisStatus.ANALYZING.name().equals(row.getCommonStatus())
                        || CommonReferenceAnalysisStatus.PERSISTING.name().equals(row.getCommonStatus()))))
                .collect(Collectors.toMap(
                        CombinedHistoryRowProjection::getCommonAnalysisId,
                        row -> orderedUuidList(row.getCommonSourceIds()),
                        (left, right) -> left,
                        java.util.LinkedHashMap::new));
        Map<UUID, CommonReferenceThumbnailAssembler.HistoryPresentation> commonPresentations =
                commonReferenceThumbnailAssembler == null || presentationSourceIdsByCommonId.isEmpty()
                        ? Map.of()
                        : commonReferenceThumbnailAssembler.assembleHistory(userId, presentationSourceIdsByCommonId);

        List<CombinedHistoryItemResponse> items = result.getContent().stream()
                .map(row -> toItem(userId, row, projectsById, commonPresentations, includeMetadata))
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
            UUID userId,
            CombinedHistoryRowProjection row,
            Map<UUID, Project> projectsById,
            Map<UUID, CommonReferenceThumbnailAssembler.HistoryPresentation> commonPresentations,
            boolean includeMetadata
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
            return new CombinedHistoryItemResponse(itemType, row.getItemId(), "COMPLETED", row.getOccurredAt(), projectItem, null);
        }

        if (itemType == CombinedHistoryItemResponse.ItemType.COMMON) {
            CommonReferenceAnalysisStatus status = CommonReferenceAnalysisStatus.valueOf(row.getCommonStatus());
            ReferenceFailure failure = row.getCommonFailure() == null ? null : ReferenceFailure.valueOf(row.getCommonFailure());
            List<UUID> sourceIds = orderedUuidList(row.getCommonSourceIds());
            List<UUID> referenceAnalysisIds = orderedUuidList(row.getCommonReferenceAnalysisIds());
            List<String> platforms = stringList(row.getCommonPlatforms());
            List<UUID> categoryIds = uuidList(row.getCommonCategoryIds());
            CommonReferenceThumbnailAssembler.HistoryPresentation presentation = commonPresentations.get(
                    row.getCommonAnalysisId());
            List<CombinedHistoryItemResponse.CommonThumbnailSlot> mosaic = presentation == null ? List.of()
                    : presentation.thumbnailMosaic().stream().map(slot -> new CombinedHistoryItemResponse.CommonThumbnailSlot(
                            slot.sourceId(), slot.platform(), slot.thumbnailUrl())).toList();
            var selectedReferences = presentation == null ? null : presentation.selectedReferences();
            CombinedHistoryItemResponse.CommonHistory common = new CombinedHistoryItemResponse.CommonHistory(
                    row.getCommonAnalysisId(), row.getCommonTitle(), sourceIds, referenceAnalysisIds,
                    categoryIds, platforms, status, failure, row.getCommonCreatedAt(), row.getCommonUpdatedAt(), mosaic,
                    selectedReferences, com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1
                            .equals(row.getCommonContractVersion())
                            ? com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1 : null,
                    includeMetadata ? row.getCommonMemo() : null);
            return new CombinedHistoryItemResponse(itemType, row.getItemId(), status.name(), row.getOccurredAt(), null, null, common);
        }

        ReferenceAnalysisStatus status = ReferenceAnalysisStatus.valueOf(row.getReferenceStatus());
        ReferenceFailure failure = row.getReferenceFailure() == null ? null : ReferenceFailure.valueOf(row.getReferenceFailure());
        List<UUID> categoryIds = uuidList(row.getCategoryIds());
        CombinedHistoryItemResponse.ReferenceHistory reference = new CombinedHistoryItemResponse.ReferenceHistory(
                row.getReferenceAnalysisId(),
                row.getSourceId(),
                row.getReferenceTitle(),
                row.getReferenceMemo(),
                row.getReferencePlatform(),
                row.getReferencePlatformVideoId(),
                referenceThumbnailStorageService == null ? null : referenceThumbnailStorageService.signForOwner(
                        userId, row.getReferenceAnalysisId(), row.getReferenceThumbnailStorageKey()),
                status,
                failure,
                row.getReferenceCreatedAt(),
                row.getReferenceUpdatedAt(),
                categoryIds
        );
        return new CombinedHistoryItemResponse(itemType, row.getItemId(), status.name(), row.getOccurredAt(), null, reference, null);
    }

    private List<UUID> uuidList(UUID[] values) {
        return values == null ? List.of() : Arrays.stream(values).filter(Objects::nonNull).distinct().sorted().toList();
    }

    private List<UUID> orderedUuidList(UUID[] values) {
        return values == null ? List.of() : Arrays.stream(values).filter(Objects::nonNull).toList();
    }

    private List<String> stringList(String[] values) {
        return values == null ? List.of() : Arrays.stream(values).filter(Objects::nonNull).toList();
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }
}
