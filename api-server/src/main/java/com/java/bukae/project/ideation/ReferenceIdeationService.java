package com.java.bukae.project.ideation;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisLineage;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.entity.HistoryItemType;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisLineageRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.service.CommonReferenceAnalysisDispatchService;
import com.java.bukae.project.service.ReferenceThumbnailStorageService;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditSettlementReason;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditService;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class ReferenceIdeationService {
    private static final String KEY_PREFIX = "reference-ideation∷";
    private final CommonReferenceAnalysisRepository commonRepository;
    private final CommonReferenceAnalysisLineageRepository lineageRepository;
    private final CommonReferenceAnalysisDispatchRepository dispatchRepository;
    private final ReferenceAnalysisRepository referenceRepository;
    private final CommonReferenceAnalysisDispatchService dispatchService;
    private final ReferenceThumbnailStorageService thumbnailStorageService;
    private final ReferenceIdeationContractValidator validator;
    private final AccountLifecycleFence accountLifecycleFence;
    private final CreditService creditService;
    private final CreditCostPolicy creditCostPolicy;
    private final CreditEventRepository creditEventRepository;

    @Autowired
    public ReferenceIdeationService(CommonReferenceAnalysisRepository commonRepository,
                                    CommonReferenceAnalysisLineageRepository lineageRepository,
                                    CommonReferenceAnalysisDispatchRepository dispatchRepository,
                                    ReferenceAnalysisRepository referenceRepository,
                                    CommonReferenceAnalysisDispatchService dispatchService,
                                    ReferenceThumbnailStorageService thumbnailStorageService,
                                    ReferenceIdeationContractValidator validator,
                                    AccountLifecycleFence accountLifecycleFence,
                                    CreditService creditService,
                                    CreditCostPolicy creditCostPolicy,
                                    CreditEventRepository creditEventRepository) {
        this.commonRepository = commonRepository;
        this.lineageRepository = lineageRepository;
        this.dispatchRepository = dispatchRepository;
        this.referenceRepository = referenceRepository;
        this.dispatchService = dispatchService;
        this.thumbnailStorageService = thumbnailStorageService;
        this.validator = validator;
        this.accountLifecycleFence = accountLifecycleFence;
        this.creditService = creditService;
        this.creditCostPolicy = creditCostPolicy;
        this.creditEventRepository = creditEventRepository;
    }

    @Value("${app.temporal.enabled:false}")
    private boolean temporalEnabled;
    @Value("${app.temporal.reference-ideation-enabled:false}")
    private boolean ideationEnabled;

    @Transactional
    public ReferenceIdeationResponse admit(UUID userId, CreateReferenceIdeationRequest request, String idempotencyKey) {
        if (userId == null) throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
        String key = requireKey(idempotencyKey);
        if (request == null || request.sources() == null || request.sources().size() != 2) throw error(ErrorCode.REFERENCE_IDEATION_SELECTION_INVALID);
        // Serialize this user's admissions so the unique idempotency row is
        // observed by both concurrent callers instead of leaking a constraint
        // violation to the loser.
        accountLifecycleFence.lockActive(userId);
        String storedKey = storedKey(key);
        CommonReferenceAnalysis existing = commonRepository.findByUserIdAndIdempotencyKey(userId, storedKey).orElse(null);
        if (existing != null) {
            if (!CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(existing.getContractVersion())) {
                throw error(ErrorCode.REFERENCE_IDEATION_IDEMPOTENCY_KEY_REUSED);
            }
            var dispatch = dispatchRepository.findByCommonAnalysisId(existing.getCommonAnalysisId())
                    .orElseThrow(() -> error(ErrorCode.REFERENCE_IDEATION_IDEMPOTENCY_KEY_REUSED));
            if (!hash(userId, key, request.sources()).equals(dispatch.getRequestHash())) {
                throw error(ErrorCode.REFERENCE_IDEATION_IDEMPOTENCY_KEY_REUSED);
            }
            return response(existing, userId);
        }
        if (!temporalEnabled || !ideationEnabled) throw error(ErrorCode.REFERENCE_IDEATION_UNAVAILABLE);
        List<ReferenceAnalysis> refs = resolveSources(userId, request.sources());
        List<UUID> sourceIds = refs.stream().map(ReferenceAnalysis::getSourceId).toList();
        String hash = hash(userId, key, request.sources());
        CommonReferenceAnalysis analysis = commonRepository.save(CommonReferenceAnalysis.createReferenceIdeation(userId, sourceIds, storedKey));
        reserveCreationCredit(userId, analysis.getCommonAnalysisId());
        List<CommonReferenceAnalysisLineage> lineage = new ArrayList<>();
        for (int i = 0; i < refs.size(); i++) lineage.add(CommonReferenceAnalysisLineage.of(
                analysis.getCommonAnalysisId(), i, refs.get(i).getSourceId(), HistoryItemType.REFERENCE,
                refs.get(i).getReferenceAnalysisId()));
        lineageRepository.saveAll(lineage);
        dispatchService.createPending(analysis, userId, storedKey, hash, workflowInput(analysis, userId, refs, hash));
        return response(analysis, userId);
    }

    @Transactional(readOnly = true)
    public ReferenceIdeationResponse getOwned(UUID userId, UUID id) {
        CommonReferenceAnalysis analysis = commonRepository.findByCommonAnalysisIdAndUserId(id, userId)
                .filter(value -> CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(value.getContractVersion()))
                .orElseThrow(() -> error(ErrorCode.REFERENCE_IDEATION_NOT_FOUND));
        return response(analysis, userId);
    }

    @Transactional(readOnly = true)
    public ReferenceIdeationHistoryResponse listOwned(UUID userId, int limit, int offset) {
        int normalizedLimit = Math.min(100, Math.max(1, limit));
        int normalizedOffset = Math.max(0, offset);
        var rows = commonRepository.findByUserIdAndContractVersionOrderByCreatedAtDescCommonAnalysisIdDesc(
                userId, CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1,
                new OffsetLimitPageable(normalizedOffset, normalizedLimit + 1,
                        Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "commonAnalysisId"))));
        boolean hasMore = rows.getContent().size() > normalizedLimit;
        List<ReferenceIdeationResponse> items = rows.getContent().subList(0, Math.min(normalizedLimit, rows.getContent().size())).stream()
                .map(row -> response(row, userId)).toList();
        return new ReferenceIdeationHistoryResponse(ReferenceIdeationHistoryResponse.SCHEMA_VERSION, items,
                normalizedLimit, normalizedOffset, hasMore);
    }

    @Transactional
    public com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse persistIdeationResult(
            UUID userId, UUID id, Map<String, Object> result, String workflowId, String runId, String requestHash
    ) {
        CommonReferenceAnalysis analysis = commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(id, userId)
                .filter(value -> CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(value.getContractVersion()))
                .orElseThrow(() -> error(ErrorCode.REFERENCE_IDEATION_NOT_FOUND));
        var dispatch = dispatchRepository.findByCommonAnalysisIdForUpdate(id)
                .orElseThrow(() -> error(ErrorCode.REFERENCE_IDEATION_INTERNAL));
        requireDispatchFence(dispatch, workflowId, runId, requestHash);
        if (analysis.getStatus() == CommonReferenceAnalysisStatus.COMPLETED
                || (analysis.getStatus() != CommonReferenceAnalysisStatus.ANALYZING
                && analysis.getStatus() != CommonReferenceAnalysisStatus.PERSISTING)) {
            if (analysis.getStatus() == CommonReferenceAnalysisStatus.COMPLETED) {
                settleCreationCreditIfPresent(id, analysis.getUserId());
            } else if (analysis.getStatus() == CommonReferenceAnalysisStatus.FAILED
                    || analysis.getStatus() == CommonReferenceAnalysisStatus.EXPIRED) {
                refundCreationCreditIfPresent(id, analysis.getUserId());
            } else {
                throw error(ErrorCode.REFERENCE_IDEATION_INTERNAL);
            }
            return com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse.from(analysis);
        }
        validator.validateBoundResult(result, analysis.getSourceIds());
        analysis.markPersisting();
        analysis.complete(new LinkedHashMap<>(result));
        settleCreationCreditIfPresent(id, analysis.getUserId());
        return com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse.from(analysis);
    }

    @Transactional
    public com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse recordIdeationFailure(
            UUID userId, UUID id, String failure, String workflowId, String runId, String requestHash
    ) {
        CommonReferenceAnalysis analysis = commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(id, userId)
                .filter(value -> CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(value.getContractVersion()))
                .orElseThrow(() -> error(ErrorCode.REFERENCE_IDEATION_NOT_FOUND));
        var dispatch = dispatchRepository.findByCommonAnalysisIdForUpdate(id)
                .orElseThrow(() -> error(ErrorCode.REFERENCE_IDEATION_INTERNAL));
        requireDispatchFence(dispatch, workflowId, runId, requestHash);
        if (analysis.getStatus() != CommonReferenceAnalysisStatus.COMPLETED
                && analysis.getStatus() != CommonReferenceAnalysisStatus.FAILED
                && analysis.getStatus() != CommonReferenceAnalysisStatus.EXPIRED) {
            if ("EXPIRED".equalsIgnoreCase(failure)) analysis.expire();
            else analysis.fail(parseFailure(failure));
        }
        if (analysis.getStatus() != CommonReferenceAnalysisStatus.COMPLETED) {
            refundCreationCreditIfPresent(id, analysis.getUserId());
        }
        return com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse.from(analysis);
    }

    private void reserveCreationCredit(UUID userId, UUID referenceId) {
        creditService.deductCredit(userId, creditCostPolicy.referenceIdeationCost(),
                "reference ideation creation", referenceId);
    }

    private void settleCreationCreditIfPresent(UUID referenceId, UUID expectedUserId) {
        var reservation = creditEventRepository.findByReferenceIdAndEventType(referenceId, CreditEventType.RESERVATION);
        if (reservation.isPresent()) {
            var event = reservation.get();
            if (event.getStatus() == CreditEventStatus.SETTLED) {
                if (!Objects.equals(event.getCommittedAmount(), event.getRequestedAmount())
                        || !Objects.equals(event.getReleasedAmount(), 0L)
                        || event.getSettlementReason() != CreditSettlementReason.SUCCESS) {
                    throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
                }
                return;
            }
            if (event.getStatus() != CreditEventStatus.RESERVED
                    || !referenceId.equals(event.getReferenceId())
                    || !expectedUserId.equals(event.getUserId())
                    || event.getEventType() != CreditEventType.RESERVATION) {
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
            }
            var settled = creditService.commitCredit(referenceId);
            if (settled == null
                    || settled.getStatus() != CreditEventStatus.SETTLED
                    || !Objects.equals(settled.getCommittedAmount(), settled.getRequestedAmount())
                    || !Objects.equals(settled.getReleasedAmount(), 0L)
                    || settled.getSettlementReason() != CreditSettlementReason.SUCCESS
                    || !referenceId.equals(settled.getReferenceId())
                    || !expectedUserId.equals(settled.getUserId())
                    || settled.getEventType() != CreditEventType.RESERVATION) {
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
            }
        }
    }

    private void refundCreationCreditIfPresent(UUID referenceId, UUID expectedUserId) {
        var released = creditService.refundCreditIfPresent(referenceId);
        if (released.isEmpty()) return;
        var event = released.get();
        if (event.getStatus() != CreditEventStatus.SETTLED
                || !Objects.equals(event.getCommittedAmount(), 0L)
                || !Objects.equals(event.getReleasedAmount(), event.getRequestedAmount())
                || event.getSettlementReason() != CreditSettlementReason.SYSTEM_FAILURE
                || event.getEventType() != CreditEventType.RESERVATION
                || !referenceId.equals(event.getReferenceId())
                || !expectedUserId.equals(event.getUserId())) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
    }

    private void requireDispatchFence(com.java.bukae.project.entity.CommonReferenceAnalysisDispatch dispatch,
                                      String workflowId, String runId, String requestHash) {
        if (!StringUtils.hasText(workflowId) || !workflowId.equals(dispatch.getWorkflowId())
                || !StringUtils.hasText(requestHash) || !requestHash.equals(dispatch.getRequestHash())) {
            throw error(ErrorCode.REFERENCE_IDEATION_INTERNAL);
        }
        if (!StringUtils.hasText(runId)) throw error(ErrorCode.REFERENCE_IDEATION_INTERNAL);
        if (dispatch.getLastRunId() == null) {
            dispatch.bindRunId(runId);
        } else if (!runId.equals(dispatch.getLastRunId())) {
            throw error(ErrorCode.REFERENCE_IDEATION_INTERNAL);
        }
    }

    private com.java.bukae.project.entity.ReferenceFailure parseFailure(String value) {
        try { return com.java.bukae.project.entity.ReferenceFailure.valueOf(value); }
        catch (RuntimeException ignored) { return com.java.bukae.project.entity.ReferenceFailure.INTERNAL; }
    }

    private List<ReferenceAnalysis> resolveSources(UUID userId, List<CreateReferenceIdeationRequest.SourceSelection> sources) {
        List<ReferenceAnalysis> refs = new ArrayList<>();
        java.util.Set<UUID> seen = new java.util.HashSet<>();
        for (CreateReferenceIdeationRequest.SourceSelection selected : sources) {
            UUID sourceId = parseUuid(selected == null ? null : selected.sourceId());
            UUID referenceAnalysisId = parseUuid(selected == null ? null : selected.referenceAnalysisId());
            if (sourceId == null || referenceAnalysisId == null || !seen.add(sourceId)) throw error(ErrorCode.REFERENCE_IDEATION_SELECTION_INVALID);
            ReferenceAnalysis ref = referenceRepository.findByReferenceAnalysisIdAndUserId(referenceAnalysisId, userId)
                    .orElseThrow(() -> error(ErrorCode.REFERENCE_IDEATION_NOT_FOUND));
            if (!sourceId.equals(ref.getSourceId()) || ref.getStatus() != ReferenceAnalysisStatus.COMPLETED
                    || !ReferenceAnalysis.CONTRACT_VERSION_V3.equals(ref.getContractVersion()) || !hasSummary(ref)) throw error(ErrorCode.REFERENCE_IDEATION_SELECTION_INVALID);
            refs.add(ref);
        }
        return refs;
    }

    private boolean hasSummary(ReferenceAnalysis ref) {
        if (ref.getResultPayload() == null || !(ref.getResultPayload().get("videoSummary") instanceof Map<?, ?> summary)) return false;
        return text(summary.get("content")) && text(summary.get("flow"))
                && summary.get("threeLineSummary") instanceof List<?> lines && lines.size() == 3 && lines.stream().allMatch(this::text);
    }

    private Map<String, Object> workflowInput(CommonReferenceAnalysis analysis, UUID userId, List<ReferenceAnalysis> refs, String hash) {
        List<Map<String, Object>> sources = refs.stream().map(ref -> {
            Map<String, Object> summary = cast(ref.getResultPayload().get("videoSummary"));
            Map<String, Object> source = new LinkedHashMap<>();
            source.put("sourceId", ref.getSourceId()); source.put("referenceAnalysisId", ref.getReferenceAnalysisId());
            source.put("videoSummary", Map.of("content", summary.get("content"), "flow", summary.get("flow"), "threeLineSummary", summary.get("threeLineSummary")));
            return source;
        }).toList();
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("schemaVersion", "common-reference-analysis-workflow.v3");
        input.put("contractVersion", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1);
        input.put("commonAnalysisId", analysis.getCommonAnalysisId()); input.put("referenceIdeationId", analysis.getCommonAnalysisId());
        input.put("userId", userId); input.put("sourceIds", refs.stream().map(ReferenceAnalysis::getSourceId).toList()); input.put("sources", sources);
        input.put("idempotencyKey", analysis.getIdempotencyKey()); input.put("requestHash", hash);
        return input;
    }

    private ReferenceIdeationResponse response(CommonReferenceAnalysis analysis, UUID userId) {
        List<com.java.bukae.project.entity.CommonReferenceAnalysisLineage> lineage = lineageRepository
                .findByIdCommonAnalysisIdOrderByIdOrdinalAsc(analysis.getCommonAnalysisId());
        List<ReferenceIdeationResponse.Source> sources = new ArrayList<>();
        for (int index = 0; index < analysis.getSourceIds().size(); index++) {
            UUID sourceId = analysis.getSourceIds().get(index);
            UUID referenceAnalysisId = lineage.size() > index ? lineage.get(index).getSelectedItemId() : null;
            ReferenceAnalysis ref = referenceAnalysisId == null ? null
                    : referenceRepository.findByReferenceAnalysisIdAndUserId(referenceAnalysisId, userId).orElse(null);
            if (ref == null && referenceAnalysisId == null) {
                ref = referenceRepository.findBySourceIdAndUserId(sourceId, userId).orElse(null);
            }
            if (ref == null) {
                sources.add(new ReferenceIdeationResponse.Source(sourceId, referenceAnalysisId, null, null, null, null));
            } else {
                sources.add(new ReferenceIdeationResponse.Source(ref.getSourceId(), ref.getReferenceAnalysisId(), ref.getPlatform(),
                        ref.getPlatformVideoId(), ref.getSourceUrl(),
                        thumbnailStorageService.signForOwner(userId, ref.getReferenceAnalysisId(), ref.getThumbnailStorageKey())));
            }
        }
        return ReferenceIdeationResponse.from(analysis, sources);
    }

    private record OffsetLimitPageable(int offset, int pageSize, Sort sort) implements org.springframework.data.domain.Pageable {
        @Override public int getPageNumber() { return offset / pageSize; }
        @Override public int getPageSize() { return pageSize; }
        @Override public long getOffset() { return offset; }
        @Override public Sort getSort() { return sort; }
        @Override public org.springframework.data.domain.Pageable next() { return new OffsetLimitPageable(offset + pageSize, pageSize, sort); }
        @Override public org.springframework.data.domain.Pageable previousOrFirst() { return hasPrevious() ? new OffsetLimitPageable(Math.max(0, offset - pageSize), pageSize, sort) : first(); }
        @Override public org.springframework.data.domain.Pageable first() { return new OffsetLimitPageable(0, pageSize, sort); }
        @Override public org.springframework.data.domain.Pageable withPage(int pageNumber) { return new OffsetLimitPageable(Math.multiplyExact(pageNumber, pageSize), pageSize, sort); }
        @Override public boolean hasPrevious() { return offset > 0; }
    }

    @SuppressWarnings("unchecked") private Map<String, Object> cast(Object value) { return (Map<String, Object>) value; }
    private boolean text(Object value) { return value instanceof String s && StringUtils.hasText(s); }
    private String requireKey(String key) { if (!StringUtils.hasText(key) || key.trim().length() > 128 || key.trim().chars().anyMatch(c -> c >= 128)) throw error(ErrorCode.REFERENCE_IDEATION_IDEMPOTENCY_KEY_REQUIRED); return key.trim(); }
    private String storedKey(String rawKey) {
        try {
            return KEY_PREFIX + java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(rawKey.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
    private UUID parseUuid(String value) { if (value == null || !value.matches("(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")) return null; return UUID.fromString(value); }
    private String hash(UUID userId, String key, List<CreateReferenceIdeationRequest.SourceSelection> sources) { String canonical = userId + "|" + key + "|" + sources; try { return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8))); } catch (Exception e) { throw new IllegalStateException(e); } }
    private BusinessException error(ErrorCode code) { return new BusinessException(code); }
}
