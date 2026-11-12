package com.java.bukae.project.service;

import com.java.bukae.project.persistence.PersistenceTimeBudget;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest;
import com.java.bukae.project.dto.request.CreateReferenceCategoryRequest;
import com.java.bukae.project.dto.request.CreateReferencePromptRequest;
import com.java.bukae.project.dto.request.ReferenceArtifactUseRequest;
import com.java.bukae.project.dto.response.ReferenceAnalysisHistoryItemResponse;
import com.java.bukae.project.dto.response.ReferenceAnalysisHistoryPageResponse;
import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.dto.response.ReferenceCategoryResponse;
import com.java.bukae.project.dto.response.ReferenceCleanupReceiptResponse;
import com.java.bukae.project.dto.response.ReferencePromptResponse;
import com.java.bukae.project.dto.response.ReferenceArtifactUseResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.entity.ReferenceCategory;
import com.java.bukae.project.entity.ReferenceCleanupStatus;
import com.java.bukae.project.entity.ReferenceCleanupTrigger;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.entity.ReferencePrompt;
import com.java.bukae.project.entity.ReferencePromptStatus;
import com.java.bukae.project.entity.ReferenceSourceType;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceCategoryRepository;
import com.java.bukae.project.repository.ReferenceCleanupReceiptRepository;
import com.java.bukae.project.repository.ReferencePromptRepository;
import com.java.bukae.project.entity.ReferenceCleanupReceipt;
import com.java.bukae.project.workflow.reference.ReferenceIntelligenceTemporalContract;
import com.java.bukae.project.workflow.reference.ReferenceWorkFileDeletePayload;
import com.java.bukae.user.entity.plan.PlanOperationType;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.URLDecoder;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class ReferenceIntelligenceService {

    private static final int MAX_CATEGORY_COUNT = 50;
    private static final int MAX_ANALYSIS_CATEGORY_COUNT = 10;
    private static final double MAX_DURATION_SEC = 180.0d;
    private static final Pattern YOUTUBE_ID = Pattern.compile("(?:shorts/|embed/|live/|v=)([A-Za-z0-9_-]{3,})");
    private static final Pattern INSTAGRAM_ID = Pattern.compile("(?:reel|reels|p|tv)/([A-Za-z0-9_-]{3,})");
    private static final Pattern TIKTOK_ID = Pattern.compile("(?:video/)([0-9]+)");

    private final ReferenceAnalysisRepository referenceAnalysisRepository;
    private final CommonReferenceAnalysisRepository commonReferenceAnalysisRepository;
    private final ReferencePromptRepository referencePromptRepository;
    private final ReferenceCategoryRepository referenceCategoryRepository;
    private final ReferenceCleanupReceiptRepository referenceCleanupReceiptRepository;
    private final AccountLifecycleFence accountLifecycleFence;
    private final PlanAccessService planAccessService;
    private final PersistenceTimeBudget persistenceTimeBudget;
    private final ReferenceAnalysisDispatchService referenceAnalysisDispatchService;
    private final ReferenceAnalysisV3CanonicalResultValidator canonicalResultValidator =
            new ReferenceAnalysisV3CanonicalResultValidator();

    @Transactional
    public ReferenceAnalysisResponse createIndividual(
            UUID userId,
            CreateReferenceAnalysisRequest request,
            String idempotencyKey
    ) {
        return createIndividual(userId, request, idempotencyKey, false);
    }

    @Transactional
    public ReferenceAnalysisResponse createIndividual(
            UUID userId, CreateReferenceAnalysisRequest request, String idempotencyKey, boolean errorContractV2
    ) {
        requireUserId(userId);
        String key = requireIdempotencyKey(idempotencyKey);
        List<UUID> categoryIds = request.categoryIds() == null ? List.of() : request.categoryIds();
        if (categoryIds.size() > MAX_ANALYSIS_CATEGORY_COUNT) {
            throw invalid("분석 categoryIds는 최대 10개까지 허용됩니다.");
        }
        ParsedSource source = parseSource(request.sourceUrl());
        Set<ReferenceCategory> categories = ownedCategories(userId, categoryIds);
        accountLifecycleFence.requireActiveForAccountMutation(userId);
        String fingerprint = ReferenceAdmissionFingerprint.of(source.normalizedUrl(),
                trimToNull(request.title()), trimToNull(request.memo()), categoryIds);
        ReferenceAnalysis existing = referenceAnalysisRepository.findByUserIdAndIdempotencyKey(userId, key).orElse(null);
        if (existing != null) {
            // Compare the immutable original input, never the user's subsequently edited metadata.
            // Legacy NULL rows keep their historical key-only replay and plan failure behavior.
            if (existing.getAdmissionFingerprint() != null
                    && !existing.getAdmissionFingerprint().equals(fingerprint)) {
                throw new BusinessException(ErrorCode.REFERENCE_ANALYSIS_IDEMPOTENCY_KEY_REUSED);
            }
            planAccessService.admit(userId, PlanOperationType.REFERENCE_ANALYSIS,
                    existing.getReferenceAnalysisId(), PlanResourceType.REFERENCE_ANALYSIS,
                    existing.getReferenceAnalysisId(), false);
            return response(existing, errorContractV2, false);
        }
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                userId,
                UUID.randomUUID(),
                source.normalizedUrl(),
                source.platform(),
                source.videoId(),
                trimToNull(request.title()),
                trimToNull(request.memo()),
                key,
                categories,
                fingerprint
        );
        ReferenceAnalysis saved = referenceAnalysisRepository.save(analysis);
        planAccessService.admit(userId, PlanOperationType.REFERENCE_ANALYSIS,
                saved.getReferenceAnalysisId(), PlanResourceType.REFERENCE_ANALYSIS,
                saved.getReferenceAnalysisId(), false);
        referenceAnalysisDispatchService.createPending(saved);
        return response(saved, errorContractV2, false);
    }

    @Transactional(readOnly = true)
    public ReferenceAnalysisResponse getIndividual(UUID userId, UUID referenceAnalysisId) {
        return getIndividual(userId, referenceAnalysisId, false);
    }

    @Transactional(readOnly = true)
    public ReferenceAnalysisResponse getIndividual(UUID userId, UUID referenceAnalysisId, boolean errorContractV2) {
        requireUserId(userId);
        ReferenceAnalysis analysis = referenceAnalysisRepository
                .findPublicByReferenceAnalysisIdAndUserId(referenceAnalysisId, userId, ReferenceAnalysis.CONTRACT_VERSION_V3)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "individual analysis를 찾을 수 없습니다."));
        return response(analysis, errorContractV2, true);
    }

    @Transactional(readOnly = true)
    public ReferenceAnalysisHistoryPageResponse history(
            UUID userId,
            int page,
            int size,
            ReferenceAnalysisStatus status,
            String sort,
            UUID categoryId,
            ProjectHistoryPlatform platform
    ) {
        requireUserId(userId);
        int normalizedPage = Math.max(0, page);
        int normalizedSize = Math.min(20, Math.max(1, size));
        Sort.Direction direction = "CREATED_AT_ASC".equalsIgnoreCase(sort)
                ? Sort.Direction.ASC
                : Sort.Direction.DESC;
        PageRequest pageRequest = PageRequest.of(normalizedPage, normalizedSize, Sort.unsorted());
        String metric = switch (sort == null ? "" : sort.toUpperCase(java.util.Locale.ROOT)) {
            case "VIEW_COUNT_DESC" -> "viewCount";
            case "LIKE_COUNT_DESC" -> "likeCount";
            case "COMMENT_COUNT_DESC" -> "commentCount";
            case "SHARE_COUNT_DESC" -> "shareCount";
            case "SAVE_COUNT_DESC" -> "saveCount";
            default -> null;
        };
        Page<ReferenceAnalysis> result = metric != null
                ? referenceAnalysisRepository.findHistoryMetricDesc(userId,
                        status == null ? null : status.name(), categoryId,
                        platform == null ? null : platform.name(), metric, pageRequest)
                : direction == Sort.Direction.ASC
                ? referenceAnalysisRepository.findHistoryCreatedAtAsc(
                        userId,
                        status == null ? null : status.name(),
                        categoryId,
                        platform == null ? null : platform.name(),
                        pageRequest)
                : referenceAnalysisRepository.findHistoryCreatedAtDesc(
                        userId,
                        status == null ? null : status.name(),
                        categoryId,
                        platform == null ? null : platform.name(),
                        pageRequest);
        List<ReferenceAnalysisHistoryItemResponse> items = result.getContent().stream()
                .map(analysis -> ReferenceAnalysisHistoryItemResponse.from(
                        analysis, artifactsAvailable(analysis)))
                .toList();
        return new ReferenceAnalysisHistoryPageResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.hasNext(),
                result.hasPrevious()
        );
    }

    @Transactional
    public ReferencePromptResponse createPrompt(UUID userId, CreateReferencePromptRequest request, String idempotencyKey) {
        requireUserId(userId);
        String key = requireIdempotencyKey(idempotencyKey);
        accountLifecycleFence.requireActiveForAccountMutation(userId);
        ReferencePrompt existing = referencePromptRepository.findByUserIdAndIdempotencyKey(userId, key).orElse(null);
        if (existing != null) {
            return ReferencePromptResponse.from(existing, promptAvailable(existing));
        }
        if (request.sourceType() == ReferenceSourceType.INDIVIDUAL) {
            ReferenceAnalysis source = ownedIndividual(userId, request.sourceId());
            if (source.getStatus() != ReferenceAnalysisStatus.COMPLETED) {
                throw invalid("완료된 individual analysis만 prompt source로 사용할 수 있습니다.");
            }
        } else {
            CommonReferenceAnalysis source = commonReferenceAnalysisRepository.findByCommonAnalysisIdAndUserId(request.sourceId(), userId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "공통 분석을 찾을 수 없습니다."));
            if (source.getStatus() != com.java.bukae.project.entity.CommonReferenceAnalysisStatus.COMPLETED) {
                throw invalid("완료된 common analysis만 prompt source로 사용할 수 있습니다.");
            }
        }
        ReferencePrompt prompt = ReferencePrompt.create(
                userId,
                request.sourceType(),
                request.sourceId(),
                request.phase(),
                request.questionNumber(),
                key
        );
        requireProResource(userId, request.sourceType(), request.sourceId());
        return ReferencePromptResponse.from(referencePromptRepository.save(prompt), true);
    }

    @Transactional(readOnly = true)
    public ReferencePromptResponse getPrompt(UUID userId, UUID promptId) {
        ReferencePrompt prompt = referencePromptRepository.findByPromptIdAndUserId(promptId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "prompt를 찾을 수 없습니다."));
        return ReferencePromptResponse.from(prompt, promptAvailable(prompt));
    }

    @Transactional
    public List<ReferenceCategoryResponse> listCategories(UUID userId) {
        requireUserId(userId);
        return referenceCategoryRepository.findAllByUserIdOrderByNameAsc(userId).stream()
                .map(ReferenceCategoryResponse::from)
                .toList();
    }

    @Transactional
    public ReferenceCategoryResponse createCategory(UUID userId, CreateReferenceCategoryRequest request) {
        requireUserId(userId);
        List<ReferenceCategory> categories = referenceCategoryRepository.findAllByUserIdOrderByNameAsc(userId);
        String name = request.name().trim();
        String normalized = name.toLowerCase(Locale.ROOT);
        if (categories.size() >= MAX_CATEGORY_COUNT) {
            throw invalid("사용자 category는 최대 50개까지 생성할 수 있습니다.");
        }
        if (referenceCategoryRepository.findByUserIdAndNormalizedName(userId, normalized).isPresent()) {
            throw invalid("동일한 category 이름이 이미 존재합니다.");
        }
        return ReferenceCategoryResponse.from(referenceCategoryRepository.save(ReferenceCategory.create(userId, name, normalized)));
    }

    @Transactional
    public ReferenceCategoryResponse updateCategory(
            UUID userId,
            UUID categoryId,
            CreateReferenceCategoryRequest request
    ) {
        requireUserId(userId);
        ReferenceCategory category = ownedCategory(userId, categoryId);
        String name = request.name().trim();
        String normalized = name.toLowerCase(Locale.ROOT);
        referenceCategoryRepository.findByUserIdAndNormalizedName(userId, normalized)
                .filter(existing -> !existing.getCategoryId().equals(categoryId))
                .ifPresent(existing -> {
                    throw invalid("동일한 category 이름이 이미 존재합니다.");
                });
        category.rename(name, normalized);
        return ReferenceCategoryResponse.from(referenceCategoryRepository.save(category));
    }

    @Transactional
    public void deleteCategory(UUID userId, UUID categoryId) {
        requireUserId(userId);
        ReferenceCategory category = ownedCategory(userId, categoryId);
        referenceCategoryRepository.deleteReferenceAnalysisLinks(categoryId);
        referenceCategoryRepository.deleteProjectLinks(categoryId);
        referenceCategoryRepository.deleteCommonAnalysisLinks(categoryId);
        referenceCategoryRepository.delete(category);
    }

    /** Temporal metadata callback boundary. Admission already reserved plan capacity. */
    @Transactional(timeout = PersistenceTimeBudget.TRANSACTION_TIMEOUT_SECONDS)
    public ReferenceAnalysisResponse markMetadataPending(UUID userId, UUID referenceAnalysisId) {
        persistenceTimeBudget.apply();
        accountLifecycleFence.requireActiveForAccountMutation(userId);
        ReferenceAnalysis analysis = ownedIndividualForUpdate(userId, referenceAnalysisId);
        if (analysis.isTerminal()) {
            return response(analysis);
        }
        planAccessService.requireAdmitted(userId, referenceAnalysisId);
        analysis.markMetadataPending();
        return response(referenceAnalysisRepository.save(analysis));
    }

    /** Validates metadata for an already admitted individual analysis. */
    @Transactional(timeout = PersistenceTimeBudget.TRANSACTION_TIMEOUT_SECONDS)
    public ReferenceAnalysisResponse authorizeAfterMetadata(
            UUID userId,
            UUID referenceAnalysisId,
            double durationSec,
            List<Map<String, Object>> timecodes
    ) {
        return authorizeAfterMetadata(
                userId,
                referenceAnalysisId,
                ReferenceDurationCanonicalizer.validateCanonical(durationSec),
                timecodes);
    }

    @Transactional(timeout = PersistenceTimeBudget.TRANSACTION_TIMEOUT_SECONDS)
    public ReferenceAnalysisResponse authorizeAfterMetadata(
            UUID userId,
            UUID referenceAnalysisId,
            BigDecimal durationSec,
            List<Map<String, Object>> timecodes
    ) {
        return authorizeAfterMetadata(userId, referenceAnalysisId, durationSec, timecodes, null);
    }

    @Transactional(timeout = PersistenceTimeBudget.TRANSACTION_TIMEOUT_SECONDS)
    public ReferenceAnalysisResponse authorizeAfterMetadata(
            UUID userId,
            UUID referenceAnalysisId,
            BigDecimal durationSec,
            List<Map<String, Object>> timecodes,
            String sourceText
    ) {
        return authorizeAfterMetadata(userId, referenceAnalysisId, durationSec, timecodes, sourceText, null);
    }

    @Transactional(timeout = PersistenceTimeBudget.TRANSACTION_TIMEOUT_SECONDS)
    public ReferenceAnalysisResponse authorizeAfterMetadata(
            UUID userId, UUID referenceAnalysisId, BigDecimal durationSec,
            List<Map<String, Object>> timecodes, String sourceText, Object sourceMetadata
    ) {
        persistenceTimeBudget.apply();
        accountLifecycleFence.requireActiveForAccountMutation(userId);
        ReferenceAnalysis analysis = ownedIndividualForUpdate(userId, referenceAnalysisId);
        if (analysis.isTerminal()) {
            return response(analysis);
        }
        planAccessService.requireAdmitted(userId, referenceAnalysisId);
        if (analysis.getStatus() == ReferenceAnalysisStatus.ANALYZING
                || analysis.getStatus() == ReferenceAnalysisStatus.PERSISTING) {
            return response(analysis);
        }
        analysis.markMetadataPending();
        validateDurationAndTimecodes(durationSec, timecodes);
        analysis.authorizeMetadata(durationSec, timecodes);
        analysis.fillTitleFromSourceText(sourceText);
        analysis.attachSourceMetadata(ReferenceSourceMetadataNormalizer.normalize(sourceMetadata));
        return response(referenceAnalysisRepository.save(analysis));
    }

    @Transactional(timeout = PersistenceTimeBudget.TRANSACTION_TIMEOUT_SECONDS)
    public ReferenceAnalysisResponse persistIndividualResult(
            UUID userId,
            UUID referenceAnalysisId,
            Map<String, Object> resultPayload,
            List<Map<String, Object>> timecodes
    ) {
        return persistIndividualResult(userId, referenceAnalysisId, resultPayload, timecodes, UUID.randomUUID());
    }

    @Transactional(timeout = PersistenceTimeBudget.TRANSACTION_TIMEOUT_SECONDS)
    public ReferenceAnalysisResponse persistIndividualResult(
            UUID userId,
            UUID referenceAnalysisId,
            Map<String, Object> resultPayload,
            List<Map<String, Object>> timecodes,
            UUID persistenceAckId
    ) {
        return persistIndividualResult(userId, referenceAnalysisId, resultPayload, timecodes, persistenceAckId, null);
    }

    @Transactional(timeout = PersistenceTimeBudget.TRANSACTION_TIMEOUT_SECONDS)
    public ReferenceAnalysisResponse persistIndividualResult(
            UUID userId,
            UUID referenceAnalysisId,
            Map<String, Object> resultPayload,
            List<Map<String, Object>> timecodes,
            UUID persistenceAckId,
            String thumbnailStorageKey
    ) {
        return persistIndividualResultOutcome(
                userId, referenceAnalysisId, resultPayload, timecodes, persistenceAckId, thumbnailStorageKey).response();
    }

    @Transactional(timeout = PersistenceTimeBudget.TRANSACTION_TIMEOUT_SECONDS)
    public ReferencePersistenceOutcome persistIndividualResultOutcome(
            UUID userId,
            UUID referenceAnalysisId,
            Map<String, Object> resultPayload,
            List<Map<String, Object>> timecodes,
            UUID persistenceAckId,
            String thumbnailStorageKey
    ) {
        persistenceTimeBudget.apply();
        accountLifecycleFence.requireActiveForAccountMutation(userId);
        ReferenceAnalysis analysis = ownedIndividualForUpdate(userId, referenceAnalysisId);
        if (analysis.isTerminal()) {
            if (analysis.getStatus() == ReferenceAnalysisStatus.COMPLETED) {
                planAccessService.complete(userId, referenceAnalysisId);
                return new ReferencePersistenceOutcome(response(analysis), "ALREADY_COMPLETED");
            }
            return new ReferencePersistenceOutcome(response(analysis), "ALREADY_TERMINAL");
        }
        planAccessService.requireAdmitted(userId, referenceAnalysisId);
        BigDecimal durationSec = analysis.getDurationSec();
        if (durationSec == null) {
            throw invalid("ANALYZING/PERSISTING 결과에는 known positive durationSec가 필요합니다.");
        }
        canonicalResultValidator.validate(resultPayload, durationSec);
        validateDurationAndTimecodes(durationSec, timecodes);
        if (thumbnailStorageKey != null && !thumbnailStorageKey.isBlank()
                && !isExpectedThumbnailKey(userId, referenceAnalysisId, thumbnailStorageKey)) {
            throw invalid("thumbnailStorageKey가 Reference 소유 경로와 일치하지 않습니다.");
        }
        analysis.markPersisting();
        analysis.attachThumbnailStorageKey(thumbnailStorageKey);
        analysis.complete(ReferenceResultPublicMapper.withoutPrivateMediaIdentity(resultPayload), persistenceAckId);
        ReferenceAnalysis saved = referenceAnalysisRepository.save(analysis);
        planAccessService.complete(userId, referenceAnalysisId);
        return new ReferencePersistenceOutcome(response(saved), "COMPLETED");
    }

    @Transactional
    public ReferenceArtifactUseResponse useArtifact(
            UUID userId,
            UUID referenceAnalysisId,
            ReferenceArtifactUseRequest request,
            String idempotencyKey
    ) {
        requireUserId(userId);
        String key = requireIdempotencyKey(idempotencyKey);
        if (request == null || request.artifactType() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        ReferenceArtifactUseRequest.ArtifactType artifactType = request.artifactType();
        accountLifecycleFence.requireActiveForAccountMutation(userId);
        ReferenceAnalysis analysis = referenceAnalysisRepository
                .findByReferenceAnalysisIdAndUserIdForUpdate(referenceAnalysisId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (analysis.getStatus() != ReferenceAnalysisStatus.COMPLETED
                || analysis.getDurationSec() == null
                || analysis.getResultPayload() == null) {
            throw new BusinessException(ErrorCode.REFERENCE_ANALYSIS_VERSION_UNSUPPORTED);
        }
        try {
            canonicalResultValidator.validate(analysis.getResultPayload(), analysis.getDurationSec());
        } catch (RuntimeException invalidV2) {
            throw new BusinessException(ErrorCode.REFERENCE_ANALYSIS_VERSION_UNSUPPORTED);
        }

        PlanOperationType action = artifactType == ReferenceArtifactUseRequest.ArtifactType.PROMPT
                ? PlanOperationType.PROMPT_COPY
                : PlanOperationType.PDF_DOWNLOAD;
        planAccessService.recordArtifactUse(userId, PlanResourceType.REFERENCE_ANALYSIS,
                referenceAnalysisId, action, key);
        return new ReferenceArtifactUseResponse(referenceAnalysisId, artifactType, true);
    }

    private boolean isExpectedThumbnailKey(UUID userId, UUID referenceAnalysisId, String thumbnailStorageKey) {
        return thumbnailStorageKey.equals(
                "users/" + userId
                        + "/projects/reference-" + referenceAnalysisId
                        + "/benchmark/submissions/reference-" + referenceAnalysisId
                        + "/thumbnail.jpg");
    }

    @Transactional(timeout = PersistenceTimeBudget.TRANSACTION_TIMEOUT_SECONDS)
    public ReferenceAnalysisResponse recordFailure(
            UUID userId,
            UUID referenceAnalysisId,
            ReferenceFailure failure
    ) {
        return recordFailureOutcome(userId, referenceAnalysisId, failure).response();
    }

    @Transactional(timeout = PersistenceTimeBudget.TRANSACTION_TIMEOUT_SECONDS)
    public ReferenceFailureOutcome recordFailureOutcome(
            UUID userId,
            UUID referenceAnalysisId,
            ReferenceFailure failure
    ) {
        persistenceTimeBudget.apply();
        accountLifecycleFence.requireActiveForAccountMutation(userId);
        ReferenceAnalysis analysis = ownedIndividualForUpdate(userId, referenceAnalysisId);
        if (analysis.isTerminal()) {
            return new ReferenceFailureOutcome(response(analysis), "ALREADY_TERMINAL");
        }
        planAccessService.fail(userId, referenceAnalysisId);
        if (failure == ReferenceFailure.EXPIRED) {
            analysis.expire();
        } else {
            analysis.fail(failure != null ? failure : ReferenceFailure.INTERNAL);
        }
        return new ReferenceFailureOutcome(
                response(referenceAnalysisRepository.save(analysis)),
                "FAILED");
    }

    public record ReferencePersistenceOutcome(ReferenceAnalysisResponse response, String accessStatus) {
    }

    public record ReferenceFailureOutcome(ReferenceAnalysisResponse response, String accessStatus) {
    }

    @Transactional
    public ReferenceCleanupReceiptResponse recordCleanupReceipt(ReferenceCleanupReceiptResponse receipt) {
        requireCleanupReceipt(receipt);
        ReferenceCleanupReceipt existingReceipt = referenceCleanupReceiptRepository
                .findBySourceIdAndWorkFileIdAndReceiptVersion(
                        receipt.sourceId(), receipt.workFileId(), receipt.receiptVersion())
                .orElse(null);
        if (existingReceipt != null) {
            if (!existingReceipt.getIdempotencyKey().equals(receipt.idempotencyKey())) {
                throw invalid("cleanup receipt idempotencyKey가 기존 receipt와 다릅니다.");
            }
            return toResponse(existingReceipt);
        }
        ReferenceAnalysis analysis = referenceAnalysisRepository.findBySourceId(receipt.sourceId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "cleanup source를 찾을 수 없습니다."));
        ReferenceCleanupReceipt storedReceipt = ReferenceCleanupReceipt.received(
                receipt.receiptVersion(), receipt.sourceId(), receipt.workFileId(), receipt.cleanupStatus(),
                receipt.idempotencyKey(), receipt.deadlineAt(), receipt.recordedAt(), receipt.attempt(),
                receipt.deletedAt(), receipt.error());
        referenceCleanupReceiptRepository.save(storedReceipt);
        analysis.recordCleanup(
                receipt.cleanupStatus(),
                receipt.idempotencyKey(),
                receipt.recordedAt(),
                receipt.deletedAt(),
                receipt.attempt(),
                receipt.error()
        );
        referenceAnalysisRepository.save(analysis);
        return receipt;
    }

    /**
     * Records durable cleanup intent and returns the exact AI-owned delete payload.
     * This method only persists/dispatches the contract; it never touches the file.
     */
    @Transactional
    public ReferenceWorkFileDeletePayload prepareReferenceCleanup(
            UUID userId,
            UUID referenceAnalysisId,
            String workFileId,
            String workFilePath,
            UUID persistenceAckId,
            LocalDateTime failedAt,
            ReferenceCleanupTrigger trigger,
            int attempt
    ) {
        ReferenceAnalysis analysis = ownedIndividual(userId, referenceAnalysisId);
        if (!StringUtils.hasText(workFileId) || !StringUtils.hasText(workFilePath) || attempt < 1) {
            throw invalid("cleanup work file와 attempt가 필요합니다.");
        }
        if (trigger != ReferenceCleanupTrigger.persistence_ack && failedAt == null) {
            throw invalid("failure cleanup에는 failedAt이 필요합니다.");
        }
        LocalDateTime deadlineAt = failedAt != null ? failedAt.plusHours(24) : LocalDateTime.now().plusHours(24);
        if (trigger == ReferenceCleanupTrigger.persistence_ack) {
            if (analysis.getStatus() != ReferenceAnalysisStatus.COMPLETED || persistenceAckId == null) {
                throw invalid("persistence_ack는 완료 결과와 persistenceAckId가 필요합니다.");
            }
            analysis.prepareCleanup(ReferenceCleanupStatus.PENDING_ACK, workFileId, workFilePath,
                    persistenceAckId, deadlineAt, attempt);
        } else if (trigger == ReferenceCleanupTrigger.failure_expiry) {
            if (analysis.getStatus() != ReferenceAnalysisStatus.FAILED || persistenceAckId != null) {
                throw invalid("failure_expiry는 ACK 없는 실패 결과에만 허용됩니다.");
            }
            analysis.prepareCleanup(ReferenceCleanupStatus.DELETE_PENDING, workFileId, workFilePath,
                    null, deadlineAt, attempt);
        } else if (trigger == ReferenceCleanupTrigger.durable_expiry) {
            if (analysis.getCleanupStatus() != ReferenceCleanupStatus.FAILED_RETRYABLE
                    || analysis.getCleanupDeadlineAt() == null) {
                throw invalid("durable_expiry는 첫 물리 삭제 실패 이후에만 허용됩니다.");
            }
            deadlineAt = analysis.getCleanupDeadlineAt();
            analysis.prepareCleanup(ReferenceCleanupStatus.DELETE_PENDING, workFileId, workFilePath,
                    analysis.getPersistenceAckId(), deadlineAt, attempt);
        } else {
            throw invalid("cleanup trigger가 올바르지 않습니다.");
        }
        referenceAnalysisRepository.save(analysis);
        UUID effectivePersistenceAckId = trigger == ReferenceCleanupTrigger.durable_expiry
                ? analysis.getPersistenceAckId() : persistenceAckId;
        return new ReferenceWorkFileDeletePayload(
                ReferenceIntelligenceTemporalContract.DELETE_PAYLOAD_VERSION,
                analysis.getSourceId(), workFileId, workFilePath, trigger.name(), effectivePersistenceAckId,
                deadlineAt, "reference-cleanup:" + analysis.getSourceId() + ":" + attempt);
    }

    private void requireCleanupReceipt(ReferenceCleanupReceiptResponse receipt) {
        if (receipt == null
                || !ReferenceIntelligenceTemporalContract.CLEANUP_RECEIPT_VERSION.equals(receipt.receiptVersion())
                || receipt.sourceId() == null
                || !StringUtils.hasText(receipt.workFileId())
                || !StringUtils.hasText(receipt.idempotencyKey())
                || receipt.deadlineAt() == null
                || receipt.recordedAt() == null
                || receipt.attempt() < 0
                || receipt.cleanupStatus() == null
                || receipt.cleanupStatus() == ReferenceCleanupStatus.NOT_APPLICABLE
                || receipt.cleanupStatus() == ReferenceCleanupStatus.PENDING_ACK
                || receipt.cleanupStatus() == ReferenceCleanupStatus.DELETE_PENDING) {
            throw invalid("cleanup receipt payload가 올바르지 않습니다.");
        }
    }

    private ReferenceCleanupReceiptResponse toResponse(ReferenceCleanupReceipt receipt) {
        return new ReferenceCleanupReceiptResponse(
                receipt.getReceiptVersion(), receipt.getSourceId(), receipt.getWorkFileId(),
                receipt.getCleanupStatus(), receipt.getIdempotencyKey(), receipt.getDeadlineAt(),
                receipt.getRecordedAt(), receipt.getAttempt(), receipt.getDeletedAt(), receipt.getError());
    }

    private ReferenceAnalysis ownedIndividual(UUID userId, UUID id) {
        requireUserId(userId);
        return referenceAnalysisRepository.findByReferenceAnalysisIdAndUserId(id, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "individual analysis를 찾을 수 없습니다."));
    }

    private ReferenceAnalysis ownedIndividualForUpdate(UUID userId, UUID id) {
        requireUserId(userId);
        return referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(id, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "individual analysis를 찾을 수 없습니다."));
    }

    private ReferenceAnalysisResponse response(ReferenceAnalysis analysis) {
        return response(analysis, false, false);
    }

    private ReferenceAnalysisResponse response(ReferenceAnalysis analysis, boolean errorContractV2, boolean includeCategories) {
        boolean artifactsAvailable = artifactsAvailable(analysis);
        if (analysis.getStatus() != ReferenceAnalysisStatus.COMPLETED) {
            return ReferenceAnalysisResponse.from(analysis, true, artifactsAvailable, errorContractV2, includeCategories);
        }
        if (analysis.getDurationSec() == null) {
            return ReferenceAnalysisResponse.from(analysis, false, artifactsAvailable, errorContractV2, includeCategories);
        }
        try {
            canonicalResultValidator.validate(analysis.getResultPayload(), analysis.getDurationSec());
            return ReferenceAnalysisResponse.from(analysis, true, artifactsAvailable, errorContractV2, includeCategories);
        } catch (RuntimeException invalidV2Result) {
            return ReferenceAnalysisResponse.from(analysis, false, false, errorContractV2, includeCategories);
        }
    }

    private boolean artifactsAvailable(ReferenceAnalysis analysis) {
        return analysis.getStatus() == ReferenceAnalysisStatus.COMPLETED
                && analysis.getResultPayload() != null
                && analysis.getReferenceAnalysisId() != null
                && planAccessService.canUseProResource(analysis.getUserId(),
                PlanResourceType.REFERENCE_ANALYSIS, analysis.getReferenceAnalysisId());
    }

    private boolean promptAvailable(ReferencePrompt prompt) {
        return prompt.getSourceId() != null && planAccessService.canUseProResource(
                prompt.getUserId(), resourceType(prompt.getSourceType()), prompt.getSourceId());
    }

    private void requireProResource(UUID userId, ReferenceSourceType sourceType, UUID sourceId) {
        if (!planAccessService.canUseProResource(userId, resourceType(sourceType), sourceId)) {
            throw new BusinessException(ErrorCode.PRO_SUBSCRIPTION_REQUIRED);
        }
    }

    private PlanResourceType resourceType(ReferenceSourceType sourceType) {
        return sourceType == ReferenceSourceType.INDIVIDUAL
                ? PlanResourceType.REFERENCE_ANALYSIS
                : PlanResourceType.IDEATION;
    }

    private Set<ReferenceCategory> ownedCategories(UUID userId, Collection<UUID> categoryIds) {
        LinkedHashSet<ReferenceCategory> categories = new LinkedHashSet<>();
        for (UUID categoryId : new LinkedHashSet<>(categoryIds)) {
            categories.add(referenceCategoryRepository.findByCategoryIdAndUserId(categoryId, userId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "category를 찾을 수 없습니다.")));
        }
        if (categories.size() != categoryIds.size()) {
            throw invalid("categoryIds는 중복될 수 없습니다.");
        }
        return categories;
    }

    private ReferenceCategory ownedCategory(UUID userId, UUID categoryId) {
        return referenceCategoryRepository.findByCategoryIdAndUserId(categoryId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "category를 찾을 수 없습니다."));
    }

    private void validateDurationAndTimecodes(BigDecimal durationSec, List<Map<String, Object>> timecodes) {
        BigDecimal canonicalDuration;
        try {
            canonicalDuration = ReferenceDurationCanonicalizer.validateCanonical(durationSec);
        } catch (ReferenceDurationContractException exception) {
            throw exception;
        }
        BigDecimal previousEnd = BigDecimal.ZERO;
        if (timecodes == null) {
            return;
        }
        for (Map<String, Object> timecode : timecodes) {
            BigDecimal start = decimal(timecode.get("startTimeSec"));
            BigDecimal end = decimal(timecode.get("endTimeSec"));
            if (start == null || end == null || start.signum() < 0 || start.compareTo(end) >= 0
                    || end.compareTo(canonicalDuration) > 0 || start.compareTo(previousEnd) < 0) {
                throw new ReferenceDurationContractException(ReferenceDurationContractException.PUBLIC_CODE);
            }
            previousEnd = end;
        }
    }

    private BigDecimal decimal(Object value) {
        try {
            return value == null ? null : ReferenceDurationCanonicalizer.decimal(value);
        } catch (ReferenceDurationContractException exception) {
            return null;
        }
    }

    private ParsedSource parseSource(String rawUrl) {
        String value = rawUrl.trim();
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw invalid("sourceUrl 형식이 올바르지 않습니다.");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) {
            throw invalid("http/https URL만 허용됩니다.");
        }
        String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";
        String path = uri.getPath() != null ? uri.getPath() : "";
        String videoId = null;
        String platform = null;
        if (host.endsWith("youtube.com") || host.equals("youtu.be")) {
            platform = "YOUTUBE";
            videoId = host.equals("youtu.be") ? firstSegment(path) : match(YOUTUBE_ID, path + "?" + uri.getQuery());
            if (videoId == null && uri.getQuery() != null) {
                videoId = queryValue(uri.getQuery(), "v");
            }
        } else if (host.endsWith("instagram.com")) {
            platform = "INSTAGRAM";
            videoId = match(INSTAGRAM_ID, path);
        } else if (host.endsWith("tiktok.com")) {
            platform = "TIKTOK";
            videoId = match(TIKTOK_ID, path);
        }
        if (platform == null || !StringUtils.hasText(videoId)) {
            throw invalid("지원하지 않는 플랫폼 또는 개별 영상 URL입니다.");
        }
        return new ParsedSource(value, platform, videoId);
    }

    private String match(Pattern pattern, String value) {
        Matcher matcher = pattern.matcher(value != null ? value : "");
        return matcher.find() ? matcher.group(1) : null;
    }

    private String firstSegment(String path) {
        if (path == null) return null;
        return List.of(path.split("/"))
                .stream()
                .filter(StringUtils::hasText)
                .findFirst()
                .orElse(null);
    }

    private String queryValue(String query, String name) {
        for (String part : query.split("&")) {
            String[] pair = part.split("=", 2);
            if (pair.length == 2 && name.equals(pair[0])) {
                return URLDecoder.decode(pair[1], StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private List<UUID> uniqueIds(List<UUID> ids) {
        List<UUID> unique = new ArrayList<>(new LinkedHashSet<>(ids));
        if (unique.size() != ids.size()) {
            throw invalid("sourceIds는 중복될 수 없습니다.");
        }
        return unique;
    }

    private String requireIdempotencyKey(String value) {
        if (!StringUtils.hasText(value) || value.trim().length() > 128) {
            throw invalid("Idempotency-Key가 필요합니다.");
        }
        return value.trim();
    }

    private void requireUserId(UUID userId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
        }
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.INVALID_INPUT_VALUE, message);
    }

    private record ParsedSource(String normalizedUrl, String platform, String videoId) {
    }
}
