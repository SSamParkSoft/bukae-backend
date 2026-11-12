package com.java.bukae.project.service;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.dto.ProjectHistorySort;
import com.java.bukae.project.dto.response.CombinedHistoryItemResponse;
import com.java.bukae.project.dto.response.CombinedHistoryPageResponse;
import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.dto.response.ReferenceSourceMetadataSummary;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.entity.HistoryItemType;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.repository.CombinedHistoryRowProjection;
import com.java.bukae.project.repository.ProjectRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class HistoryService {

    private final ProjectRepository projectRepository;
    private final ProjectRetentionFeatureGate projectRetentionFeatureGate;
    private final ProjectHistoryItemMapper projectHistoryItemMapper;
    private final Clock applicationClock;
    private final CommonReferenceThumbnailAssembler commonReferenceThumbnailAssembler;
    private final TransactionTemplate projectReadTransaction;

    @Autowired
    public HistoryService(
            ProjectRepository projectRepository,
            ProjectRetentionFeatureGate projectRetentionFeatureGate,
            ProjectHistoryItemMapper projectHistoryItemMapper,
            Clock applicationClock,
            CommonReferenceThumbnailAssembler commonReferenceThumbnailAssembler,
            PlatformTransactionManager transactionManager
    ) {
        this.projectRepository = projectRepository;
        this.projectRetentionFeatureGate = projectRetentionFeatureGate;
        this.projectHistoryItemMapper = projectHistoryItemMapper;
        this.applicationClock = applicationClock;
        this.commonReferenceThumbnailAssembler = Objects.requireNonNull(commonReferenceThumbnailAssembler);
        this.projectReadTransaction = new TransactionTemplate(Objects.requireNonNull(transactionManager));
        this.projectReadTransaction.setReadOnly(true);
    }

    public CombinedHistoryPageResponse getHistory(
            UUID userId,
            ProjectHistoryPlatform platform,
            ProjectHistorySort sort,
            int page,
            int size
    ) {
        return getHistory(userId, platform, sort, null, null, false, page, size);
    }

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
        return getHistory(userId, platform, sort, categoryId, itemType, includeMetadata, page, size, false);
    }

    public CombinedHistoryPageResponse getHistory(
            UUID userId, ProjectHistoryPlatform platform, ProjectHistorySort sort, UUID categoryId,
            HistoryItemType itemType, boolean includeMetadata, int page, int size, boolean errorContractV2
    ) {
        int normalizedPage = Math.max(0, page);
        int normalizedSize = Math.min(20, Math.max(1, size));
        ProjectHistorySort normalizedSort = sort == null ? ProjectHistorySort.NEWEST : sort;
        PageRequest pageRequest = PageRequest.of(normalizedPage, normalizedSize);
        Slice<CombinedHistoryRowProjection> result = projectRepository.findCombinedHistory(
                userId,
                platform != null ? platform.name() : null,
                normalizedSort.name(),
                categoryId,
                itemType != null ? itemType.name() : null,
                projectRetentionFeatureGate.enforcementEnabled(),
                now(),
                pageRequest);

        List<UUID> projectIds = result.getContent().stream()
                .map(CombinedHistoryRowProjection::getProjectId).filter(Objects::nonNull).toList();
        Map<UUID, ProjectHistoryItemResponse> projectsById = projectIds.isEmpty() ? Map.of()
                : projectReadTransaction.execute(status -> projectRepository.findAllById(projectIds).stream()
                        .collect(Collectors.toMap(Project::getProjectId, project -> {
                            ProjectHistoryItemResponse mapped = projectHistoryItemMapper.toResponse(project);
                            if (mapped.generationRequestId() == null) {
                                throw new IllegalStateException("combined history project requires generationRequestId");
                            }
                            return mapped;
                        })));

        List<CombinedHistoryItemResponse> items = result.getContent().stream()
                .map(row -> toItem(row, projectsById, includeMetadata, errorContractV2))
                .toList();
        return new CombinedHistoryPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.hasPrevious(),
                result.hasNext()
        );
    }

    private CombinedHistoryItemResponse toItem(
            CombinedHistoryRowProjection row,
            Map<UUID, ProjectHistoryItemResponse> projectsById,
            boolean includeMetadata,
            boolean errorContractV2
    ) {
        CombinedHistoryItemResponse.ItemType itemType = CombinedHistoryItemResponse.ItemType.valueOf(row.getItemType());
        if (itemType == CombinedHistoryItemResponse.ItemType.PROJECT) {
            ProjectHistoryItemResponse projectItem = projectsById.get(row.getProjectId());
            if (projectItem == null) {
                throw new IllegalStateException("combined history project projection is missing its project row");
            }
            return new CombinedHistoryItemResponse(itemType, row.getItemId(), "COMPLETED", row.getOccurredAt(), projectItem, null);
        }

        if (itemType == CombinedHistoryItemResponse.ItemType.COMMON) {
            CommonReferenceAnalysisStatus status = CommonReferenceAnalysisStatus.valueOf(row.getCommonStatus());
            ReferenceFailure failure = publicFailure(row.getCommonFailure(), errorContractV2);
            List<UUID> sourceIds = orderedUuidList(row.getCommonSourceIds());
            List<UUID> referenceAnalysisIds = orderedUuidList(row.getCommonReferenceAnalysisIds());
            List<String> platforms = stringList(row.getCommonPlatforms());
            List<UUID> categoryIds = uuidList(row.getCommonCategoryIds());
            boolean present = status == CommonReferenceAnalysisStatus.COMPLETED
                    || (com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1
                            .equals(row.getCommonContractVersion())
                    && (status == CommonReferenceAnalysisStatus.QUEUED
                        || status == CommonReferenceAnalysisStatus.ANALYZING
                        || status == CommonReferenceAnalysisStatus.PERSISTING));
            CommonReferenceThumbnailAssembler.HistoryPresentation presentation = present
                    ? commonReferenceThumbnailAssembler.assembleHistory(sourceIds, row) : null;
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
        ReferenceFailure failure = publicFailure(row.getReferenceFailure(), errorContractV2);
        List<UUID> categoryIds = uuidList(row.getCategoryIds());
        CombinedHistoryItemResponse.ReferenceHistory reference = new CombinedHistoryItemResponse.ReferenceHistory(
                row.getReferenceAnalysisId(),
                row.getSourceId(),
                row.getReferenceTitle(),
                row.getReferenceMemo(),
                row.getReferencePlatform(),
                row.getReferencePlatformVideoId(),
                null,
                status,
                failure,
                row.getReferenceCreatedAt(),
                row.getReferenceUpdatedAt(),
                categoryIds,
                includeMetadata ? ReferenceSourceMetadataSummary.fromJson(
                        row.getReferenceSourceMetadata()) : null
        );
        return new CombinedHistoryItemResponse(itemType, row.getItemId(), status.name(), row.getOccurredAt(), null, reference, null);
    }

    private ReferenceFailure publicFailure(String code, boolean errorContractV2) {
        ReferenceFailure stored = code == null ? null : ReferenceFailure.valueOf(code);
        // Legacy strict enum consumers cannot deserialize the newly persisted failure values.
        return errorContractV2 ? stored
                : com.java.bukae.project.dto.response.ReferenceFailurePublicMapper.legacyFailure(stored);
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
