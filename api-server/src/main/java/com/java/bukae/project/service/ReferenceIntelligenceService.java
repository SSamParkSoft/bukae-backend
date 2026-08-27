package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.CreateCommonReferenceAnalysisRequest;
import com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest;
import com.java.bukae.project.dto.request.CreateReferenceCategoryRequest;
import com.java.bukae.project.dto.request.CreateReferencePromptRequest;
import com.java.bukae.project.dto.request.ReferenceArtifactUnlockRequest;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.dto.response.ReferenceAnalysisHistoryItemResponse;
import com.java.bukae.project.dto.response.ReferenceAnalysisHistoryPageResponse;
import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.dto.response.ReferenceCategoryResponse;
import com.java.bukae.project.dto.response.ReferenceCleanupReceiptResponse;
import com.java.bukae.project.dto.response.ReferencePromptResponse;
import com.java.bukae.project.dto.response.ReferenceArtifactUnlockResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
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
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserGrade;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditService;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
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
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class ReferenceIntelligenceService {

    private static final int MAX_CATEGORY_COUNT = 50;
    private static final int MAX_ANALYSIS_CATEGORY_COUNT = 10;
    private static final int MAX_COMMON_SOURCE_COUNT = 5;
    private static final double MAX_DURATION_SEC = 180.0d;
    private static final Pattern YOUTUBE_ID = Pattern.compile("(?:shorts/|embed/|live/|v=)([A-Za-z0-9_-]{3,})");
    private static final Pattern INSTAGRAM_ID = Pattern.compile("(?:reel|reels|p|tv)/([A-Za-z0-9_-]{3,})");
    private static final Pattern TIKTOK_ID = Pattern.compile("(?:video/)([0-9]+)");

    private final ReferenceAnalysisRepository referenceAnalysisRepository;
    private final CommonReferenceAnalysisRepository commonReferenceAnalysisRepository;
    private final ReferencePromptRepository referencePromptRepository;
    private final ReferenceCategoryRepository referenceCategoryRepository;
    private final ReferenceCleanupReceiptRepository referenceCleanupReceiptRepository;
    private final UserRepository userRepository;
    private final CreditService creditService;
    private final CreditLedgerService creditLedgerService;
    private final CreditEventRepository creditEventRepository;
    private final AccountLifecycleFence accountLifecycleFence;
    private final CreditCostPolicy creditCostPolicy;
    private final ReferenceAnalysisDispatchService referenceAnalysisDispatchService;
    private final ReferenceAnalysisV3CanonicalResultValidator canonicalResultValidator =
            new ReferenceAnalysisV3CanonicalResultValidator();

    @Transactional
    public ReferenceAnalysisResponse createIndividual(
            UUID userId,
            CreateReferenceAnalysisRequest request,
            String idempotencyKey
    ) {
        requireUserId(userId);
        String key = requireIdempotencyKey(idempotencyKey);
        ReferenceAnalysis existing = referenceAnalysisRepository.findByUserIdAndIdempotencyKey(userId, key).orElse(null);
        if (existing != null) {
            return response(existing);
        }
        List<UUID> categoryIds = request.categoryIds() == null ? List.of() : request.categoryIds();
        if (categoryIds.size() > MAX_ANALYSIS_CATEGORY_COUNT) {
            throw invalid("분석 categoryIds는 최대 10개까지 허용됩니다.");
        }
        ParsedSource source = parseSource(request.sourceUrl());
        Set<ReferenceCategory> categories = ownedCategories(userId, categoryIds);
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                userId,
                UUID.randomUUID(),
                source.normalizedUrl(),
                source.platform(),
                source.videoId(),
                trimToNull(request.title()),
                trimToNull(request.memo()),
                key,
                categories
        );
        ReferenceAnalysis saved = referenceAnalysisRepository.save(analysis);
        referenceAnalysisDispatchService.createPending(saved);
        return response(saved);
    }

    @Transactional(readOnly = true)
    public ReferenceAnalysisResponse getIndividual(UUID userId, UUID referenceAnalysisId) {
        requireUserId(userId);
        ReferenceAnalysis analysis = referenceAnalysisRepository
                .findPublicByReferenceAnalysisIdAndUserId(referenceAnalysisId, userId, ReferenceAnalysis.CONTRACT_VERSION_V3)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "individual analysis를 찾을 수 없습니다."));
        return response(analysis);
    }

    @Transactional(readOnly = true)
    public ReferenceAnalysisHistoryPageResponse history(
            UUID userId,
            int page,
            int size,
            ReferenceAnalysisStatus status,
            String sort,
            UUID categoryId
    ) {
        requireUserId(userId);
        int normalizedPage = Math.max(0, page);
        int normalizedSize = Math.min(20, Math.max(1, size));
        Sort.Direction direction = "CREATED_AT_ASC".equalsIgnoreCase(sort)
                ? Sort.Direction.ASC
                : Sort.Direction.DESC;
        PageRequest pageRequest = PageRequest.of(normalizedPage, normalizedSize, Sort.unsorted());
        Page<ReferenceAnalysis> result = direction == Sort.Direction.ASC
                ? referenceAnalysisRepository.findHistoryCreatedAtAsc(
                        userId,
                        status == null ? null : status.name(),
                        categoryId,
                        pageRequest)
                : referenceAnalysisRepository.findHistoryCreatedAtDesc(
                        userId,
                        status == null ? null : status.name(),
                        categoryId,
                        pageRequest);
        List<ReferenceAnalysisHistoryItemResponse> items = result.getContent().stream()
                .map(ReferenceAnalysisHistoryItemResponse::from)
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
    public CommonReferenceAnalysisResponse createCommon(
            UUID userId,
            CreateCommonReferenceAnalysisRequest request,
            String idempotencyKey
    ) {
        requireUserId(userId);
        String key = requireIdempotencyKey(idempotencyKey);
        CommonReferenceAnalysis existing = commonReferenceAnalysisRepository.findByUserIdAndIdempotencyKey(userId, key).orElse(null);
        if (existing != null) {
            return CommonReferenceAnalysisResponse.from(existing);
        }
        List<UUID> sourceIds = uniqueIds(request.sourceIds());
        int requiredMin = isPro(userId) ? 2 : 2;
        int allowedMax = isPro(userId) ? MAX_COMMON_SOURCE_COUNT : 2;
        if (sourceIds.size() < requiredMin || sourceIds.size() > allowedMax) {
            throw invalid("공통 분석 sourceIds는 Beta 정확히 2개, Pro 2~5개여야 합니다.");
        }
        List<ReferenceAnalysis> sources = referenceAnalysisRepository.findAllBySourceIdInAndUserId(sourceIds, userId);
        if (sources.size() != sourceIds.size()
                || sources.stream().anyMatch(source -> source.getStatus() != ReferenceAnalysisStatus.COMPLETED)) {
            throw invalid("완료된 본인 소스만 공통 분석에 사용할 수 있습니다.");
        }
        CommonReferenceAnalysis analysis = CommonReferenceAnalysis.create(userId, sourceIds, trimToNull(request.title()), key);
        return CommonReferenceAnalysisResponse.from(commonReferenceAnalysisRepository.save(analysis));
    }

    @Transactional(readOnly = true)
    public CommonReferenceAnalysisResponse getCommon(UUID userId, UUID commonAnalysisId) {
        return CommonReferenceAnalysisResponse.from(commonReferenceAnalysisRepository.findByCommonAnalysisIdAndUserId(commonAnalysisId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "공통 분석을 찾을 수 없습니다.")));
    }

    @Transactional
    public ReferencePromptResponse createPrompt(UUID userId, CreateReferencePromptRequest request, String idempotencyKey) {
        requireUserId(userId);
        String key = requireIdempotencyKey(idempotencyKey);
        ReferencePrompt existing = referencePromptRepository.findByUserIdAndIdempotencyKey(userId, key).orElse(null);
        if (existing != null) {
            return ReferencePromptResponse.from(existing);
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
        return ReferencePromptResponse.from(referencePromptRepository.save(prompt));
    }

    @Transactional(readOnly = true)
    public ReferencePromptResponse getPrompt(UUID userId, UUID promptId) {
        return ReferencePromptResponse.from(referencePromptRepository.findByPromptIdAndUserId(promptId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "prompt를 찾을 수 없습니다.")));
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

    /**
     * Temporal fetchReferenceMetadata callback boundary. This is the only credit gate.
     */
    @Transactional
    public ReferenceAnalysisResponse markMetadataPending(UUID userId, UUID referenceAnalysisId) {
        ReferenceAnalysis analysis = ownedIndividual(userId, referenceAnalysisId);
        if (analysis.isTerminal()) {
            return response(analysis);
        }
        analysis.markMetadataPending();
        return response(referenceAnalysisRepository.save(analysis));
    }

    /**
     * Authorizes a validated metadata result and reserves the existing individual-analysis credit cost once.
     */
    @Transactional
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

    @Transactional
    public ReferenceAnalysisResponse authorizeAfterMetadata(
            UUID userId,
            UUID referenceAnalysisId,
            BigDecimal durationSec,
            List<Map<String, Object>> timecodes
    ) {
        ReferenceAnalysis analysis = ownedIndividual(userId, referenceAnalysisId);
        if (analysis.isTerminal() || analysis.isCreditAuthorized()) {
            return response(analysis);
        }
        analysis.markMetadataPending();
        validateDurationAndTimecodes(durationSec, timecodes);
        creditService.deductCredit(
                userId,
                creditCostPolicy.maxReferenceAnalysisCost(),
                "reference intelligence individual analysis",
                referenceAnalysisId
        );
        analysis.authorizeMetadata(durationSec, timecodes);
        return response(referenceAnalysisRepository.save(analysis));
    }

    @Transactional
    public ReferenceAnalysisResponse persistIndividualResult(
            UUID userId,
            UUID referenceAnalysisId,
            Map<String, Object> resultPayload,
            List<Map<String, Object>> timecodes
    ) {
        return persistIndividualResult(userId, referenceAnalysisId, resultPayload, timecodes, UUID.randomUUID());
    }

    @Transactional
    public ReferenceAnalysisResponse persistIndividualResult(
            UUID userId,
            UUID referenceAnalysisId,
            Map<String, Object> resultPayload,
            List<Map<String, Object>> timecodes,
            UUID persistenceAckId
    ) {
        return persistIndividualResult(userId, referenceAnalysisId, resultPayload, timecodes, persistenceAckId, null);
    }

    @Transactional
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

    @Transactional
    public ReferencePersistenceOutcome persistIndividualResultOutcome(
            UUID userId,
            UUID referenceAnalysisId,
            Map<String, Object> resultPayload,
            List<Map<String, Object>> timecodes,
            UUID persistenceAckId,
            String thumbnailStorageKey
    ) {
        ReferenceAnalysis analysis = ownedIndividual(userId, referenceAnalysisId);
        if (analysis.isTerminal()) {
            if (analysis.getStatus() == ReferenceAnalysisStatus.COMPLETED
                    && isV2Result(analysis)
                    && persistenceAckId != null
                    && persistenceAckId.equals(analysis.getPersistenceAckId())) {
                CreditEvent reservation = creditEventRepository
                        .findByReferenceIdAndEventType(referenceAnalysisId, CreditEventType.RESERVATION)
                        .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT));
                long expectedCost = creditCostPolicy.referenceAnalysisCost(
                        creditCostPolicy.tierForDurationSec(analysis.getDurationSec().doubleValue()));
                if (!userId.equals(reservation.getUserId())
                        || reservation.getRequestedAmount() != expectedCost
                        || reservation.getStatus() != CreditEventStatus.RESERVED
                                && reservation.getStatus() != CreditEventStatus.SETTLED) {
                    throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
                }
                if (reservation.getStatus() == CreditEventStatus.RESERVED) {
                    creditService.settleCredit(referenceAnalysisId, expectedCost);
                    return new ReferencePersistenceOutcome(response(analysis), "RECONCILED");
                }
            }
            return new ReferencePersistenceOutcome(response(analysis), "ALREADY_SETTLED");
        }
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
        creditService.settleCredit(
                referenceAnalysisId,
                creditCostPolicy.referenceAnalysisCost(creditCostPolicy.tierForDurationSec(durationSec.doubleValue())));
        return new ReferencePersistenceOutcome(response(saved), "COMMITTED");
    }

    private boolean isV2Result(ReferenceAnalysis analysis) {
        return analysis.getResultPayload() != null
                && "reference_analysis.v2".equals(analysis.getResultPayload().get("schemaVersion"));
    }

    @Transactional
    public ReferenceArtifactUnlockResponse unlockArtifact(
            UUID userId,
            UUID referenceAnalysisId,
            ReferenceArtifactUnlockRequest request,
            String idempotencyKey
    ) {
        requireUserId(userId);
        String key = requireIdempotencyKey(idempotencyKey);
        if (request == null || request.artifactType() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        ReferenceArtifactUnlockRequest.ArtifactType artifactType = request.artifactType();
        accountLifecycleFence.lockActive(userId);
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

        long cost = artifactType == ReferenceArtifactUnlockRequest.ArtifactType.PROMPT
                ? creditCostPolicy.referencePromptUnlockCost()
                : creditCostPolicy.referenceReportUnlockCost();
        UUID ledgerReferenceId = artifactReferenceId(referenceAnalysisId, artifactType);
        String description = "Reference artifact unlock: " + artifactType.name();
        creditEventRepository.lockIdempotencyKey(key);
        CreditEvent existing = creditEventRepository.findByIdempotencyKey(key).orElse(null);
        if (existing != null && (!existing.getUserId().equals(userId)
                || !existing.getRequestedAmount().equals(cost)
                || !ledgerReferenceId.equals(existing.getReferenceId())
                || !description.equals(existing.getDescription()))) {
            throw new BusinessException(ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
        }
        boolean alreadyUnlocked = artifactType == ReferenceArtifactUnlockRequest.ArtifactType.PROMPT
                ? analysis.isPromptUnlocked() : analysis.isReportUnlocked();
        if (alreadyUnlocked) {
            return unlockResponse(analysis, artifactType, false, 0L, creditService.getBalance(userId), true);
        }
        if (existing == null) {
            creditLedgerService.reserve(userId, cost, key, ledgerReferenceId, description);
            creditLedgerService.settle(ledgerReferenceId, cost);
        } else {
            creditLedgerService.settle(ledgerReferenceId, cost);
        }
        LocalDateTime unlockedAt = LocalDateTime.now();
        if (artifactType == ReferenceArtifactUnlockRequest.ArtifactType.PROMPT) {
            analysis.unlockPrompt(unlockedAt);
        } else {
            analysis.unlockReport(unlockedAt);
        }
        return unlockResponse(referenceAnalysisRepository.save(analysis), artifactType,
                true, cost, creditService.getBalance(userId), false);
    }

    private static UUID artifactReferenceId(UUID referenceAnalysisId,
                                            ReferenceArtifactUnlockRequest.ArtifactType artifactType) {
        return UUID.nameUUIDFromBytes(("reference-artifact:v1:" + referenceAnalysisId + ":" + artifactType.name())
                .getBytes(StandardCharsets.UTF_8));
    }

    private ReferenceArtifactUnlockResponse unlockResponse(
            ReferenceAnalysis analysis,
            ReferenceArtifactUnlockRequest.ArtifactType artifactType,
            boolean chargedNow,
            long chargedCredits,
            long remainingBalance,
            boolean idempotentReplay
    ) {
        return new ReferenceArtifactUnlockResponse(
                analysis.getReferenceAnalysisId(), artifactType, true, chargedNow, chargedCredits,
                remainingBalance, analysis.isPromptUnlocked(), analysis.isReportUnlocked(), idempotentReplay);
    }

    private boolean isExpectedThumbnailKey(UUID userId, UUID referenceAnalysisId, String thumbnailStorageKey) {
        return thumbnailStorageKey.equals(
                "users/" + userId
                        + "/projects/reference-" + referenceAnalysisId
                        + "/benchmark/submissions/reference-" + referenceAnalysisId
                        + "/thumbnail.jpg");
    }

    @Transactional
    public ReferenceAnalysisResponse recordFailure(
            UUID userId,
            UUID referenceAnalysisId,
            ReferenceFailure failure
    ) {
        return recordFailureOutcome(userId, referenceAnalysisId, failure).response();
    }

    @Transactional
    public ReferenceFailureOutcome recordFailureOutcome(
            UUID userId,
            UUID referenceAnalysisId,
            ReferenceFailure failure
    ) {
        ReferenceAnalysis analysis = ownedIndividual(userId, referenceAnalysisId);
        if (analysis.isTerminal()) {
            return new ReferenceFailureOutcome(response(analysis), "ALREADY_SETTLED");
        }
        boolean wasAuthorized = analysis.isCreditAuthorized();
        if (analysis.isCreditAuthorized()) {
            creditService.refundCreditIfPresent(referenceAnalysisId);
            analysis.revokeCreditAuthorization();
        }
        if (failure == ReferenceFailure.EXPIRED) {
            analysis.expire();
        } else {
            analysis.fail(failure != null ? failure : ReferenceFailure.INTERNAL);
        }
        return new ReferenceFailureOutcome(
                response(referenceAnalysisRepository.save(analysis)),
                wasAuthorized ? "RELEASED" : "ABSENT");
    }

    public record ReferencePersistenceOutcome(ReferenceAnalysisResponse response, String creditStatus) {
    }

    public record ReferenceFailureOutcome(ReferenceAnalysisResponse response, String creditStatus) {
    }

    @Transactional
    public CommonReferenceAnalysisResponse persistCommonResult(
            UUID userId,
            UUID commonAnalysisId,
            Map<String, Object> resultPayload
    ) {
        CommonReferenceAnalysis analysis = commonReferenceAnalysisRepository.findByCommonAnalysisIdAndUserId(commonAnalysisId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "공통 분석을 찾을 수 없습니다."));
        analysis.complete(resultPayload);
        return CommonReferenceAnalysisResponse.from(commonReferenceAnalysisRepository.save(analysis));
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

    private ReferenceAnalysisResponse response(ReferenceAnalysis analysis) {
        if (analysis.getStatus() != ReferenceAnalysisStatus.COMPLETED) {
            return ReferenceAnalysisResponse.from(analysis, true);
        }
        if (analysis.getDurationSec() == null) {
            return ReferenceAnalysisResponse.from(analysis, false);
        }
        try {
            canonicalResultValidator.validate(analysis.getResultPayload(), analysis.getDurationSec());
            return ReferenceAnalysisResponse.from(analysis, true);
        } catch (RuntimeException invalidV2Result) {
            return ReferenceAnalysisResponse.from(analysis, false);
        }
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

    private boolean isPro(UUID userId) {
        return userRepository.findById(userId)
                .map(User::getMembership)
                .map(membership -> membership.getGrade() == UserGrade.PRO || membership.getGrade() == UserGrade.PREMIUM)
                .orElse(false);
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
