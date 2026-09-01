package com.java.bukae.project.service;

import com.java.bukae.project.dto.request.CommonHistorySelection;
import com.java.bukae.project.dto.request.CreateCommonHistoryRequest;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisSelectedReferencesResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.BenchmarkSubmissionStatus;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisLineage;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatch;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.entity.HistoryItemType;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisLineageRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisTemporalContract;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CommonReferenceAnalysisService {

    private static final int MAX_DEPTH = 8;

    private final CommonReferenceAnalysisRepository commonRepository;
    private final CommonReferenceAnalysisLineageRepository lineageRepository;
    private final CommonReferenceAnalysisDispatchRepository dispatchRepository;
    private final ReferenceAnalysisRepository referenceRepository;
    private final ProjectRepository projectRepository;
    private final BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    private final BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    private final ReferenceHistoryLeafNormalizer leafNormalizer;
    private final CommonReferenceThumbnailAssembler thumbnailAssembler;
    private final CommonReferenceAnalysisDispatchService dispatchService;
    private final com.java.bukae.user.repository.account.UserRepository userRepository;
    private final ReferenceAnalysisV3CanonicalResultValidator canonicalResultValidator =
            new ReferenceAnalysisV3CanonicalResultValidator();
    private final CommonReferenceAnalysisContractValidator commonContractValidator =
            new CommonReferenceAnalysisContractValidator();

    @Transactional
    public CommonReferenceAnalysisResponse admit(UUID userId, CreateCommonHistoryRequest request, String idempotencyKey) {
        if (userId == null) throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
        String key = requireIdempotencyKey(idempotencyKey);
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw error(ErrorCode.COMMON_SELECTION_EMPTY);
        }
        CommonReferenceAnalysis existing = commonRepository.findByUserIdAndIdempotencyKey(userId, key).orElse(null);
        if (existing != null) {
            CommonReferenceAnalysisDispatch dispatch = dispatchRepository.findByCommonAnalysisId(existing.getCommonAnalysisId()).orElse(null);
            String currentHash = requestHash(userId, key, request.items(), existing.getSourceIds());
            if (dispatch != null && !currentHash.equals(dispatch.getRequestHash())) {
                throw error(ErrorCode.COMMON_IDEMPOTENCY_KEY_REUSED);
            }
            return response(existing);
        }
        int selectedLimit = 5;
        if (request.items().size() < 2 || request.items().size() > selectedLimit) {
            throw error(ErrorCode.COMMON_SELECTION_CARDINALITY);
        }
        List<Selection> selections = parseSelections(request.items());
        List<UUID> sourceIds = new ArrayList<>();
        List<SelectedLeaf> lineage = new ArrayList<>();
        Set<String> selected = new HashSet<>();
        for (Selection selection : selections) {
            if (!selected.add(selection.type() + ":" + selection.id())) throw error(ErrorCode.COMMON_SELECTION_DUPLICATE);
            expand(userId, selection, 0, new HashSet<>(), sourceIds, lineage);
        }
        if (sourceIds.size() < 2 || sourceIds.size() > 5) {
            throw error(sourceIds.size() > 5 ? ErrorCode.COMMON_LEAF_UNAVAILABLE : ErrorCode.COMMON_SELECTION_CARDINALITY);
        }
        String plan = "REFERENCE";
        String hash = requestHash(userId, key, request.items(), sourceIds);
        CommonReferenceAnalysis analysis = commonRepository.save(CommonReferenceAnalysis.create(
                userId, sourceIds, trimToNull(request.title()), key));
        List<CommonReferenceAnalysisLineage> rows = new ArrayList<>();
        for (int index = 0; index < lineage.size(); index++) {
            SelectedLeaf leaf = lineage.get(index);
            rows.add(CommonReferenceAnalysisLineage.of(
                    analysis.getCommonAnalysisId(), index, leaf.sourceId(), leaf.selectedType(), leaf.selectedId()));
        }
        lineageRepository.saveAll(rows);
        dispatchService.createPending(analysis, userId, key, hash, workflowInput(analysis, userId, plan, sourceIds, hash));
        return response(analysis);
    }

    @Transactional(readOnly = true)
    public CommonReferenceAnalysisResponse getOwned(UUID userId, UUID id) {
        CommonReferenceAnalysis analysis = commonRepository.findByCommonAnalysisIdAndUserId(id, userId)
                .orElseThrow(() -> error(ErrorCode.COMMON_ITEM_NOT_FOUND));
        if (!CommonReferenceAnalysis.CONTRACT_VERSION_V3.equals(analysis.getContractVersion())) {
            throw error(ErrorCode.COMMON_ITEM_NOT_FOUND);
        }
        return response(analysis);
    }

    @Transactional(readOnly = true)
    public CommonReferenceAnalysisSelectedReferencesResponse getOwnedWithSelectedReferences(UUID userId, UUID id) {
        CommonReferenceAnalysis analysis = commonRepository.findByCommonAnalysisIdAndUserId(id, userId)
                .orElseThrow(() -> error(ErrorCode.COMMON_ITEM_NOT_FOUND));
        if (!CommonReferenceAnalysis.CONTRACT_VERSION_V3.equals(analysis.getContractVersion())) {
            throw error(ErrorCode.COMMON_ITEM_NOT_FOUND);
        }
        try {
            CommonReferenceThumbnailAssembler.CompletedPresentation presentation = thumbnailAssembler.assembleCompleted(
                    analysis.getUserId(), analysis.getCommonAnalysisId(), analysis.getSourceIds(), analysis.getStatus());
            return new CommonReferenceAnalysisSelectedReferencesResponse(
                    CommonReferenceAnalysisResponse.from(analysis, presentation.thumbnailMosaic()),
                    presentation.selectedReferences());
        } catch (IllegalStateException invalidLineage) {
            throw error(ErrorCode.COMMON_INTERNAL);
        }
    }

    @Transactional
    public CommonReferenceAnalysisResponse markAnalyzing(UUID userId, UUID id) {
        CommonReferenceAnalysis analysis = ownedForUpdate(userId, id);
        analysis.markAnalyzing();
        return response(analysis);
    }

    @Transactional
    public CommonReferenceAnalysisResponse persistResult(UUID userId, UUID id, Map<String, Object> rawResult,
                                                         List<Map<String, Object>> submittedLeaves) {
        CommonReferenceAnalysis analysis = ownedForUpdate(userId, id);
        if (!CommonReferenceAnalysis.CONTRACT_VERSION_V3.equals(analysis.getContractVersion())) {
            throw error(ErrorCode.COMMON_INTERNAL);
        }
        if (analysis.getStatus() == CommonReferenceAnalysisStatus.COMPLETED) return response(analysis);
        if (analysis.getStatus() != CommonReferenceAnalysisStatus.ANALYZING
                && analysis.getStatus() != CommonReferenceAnalysisStatus.PERSISTING) return response(analysis);
        if (rawResult == null || !CommonReferenceAnalysisTemporalContract.RAW_RESULT_VERSION.equals(rawResult.get("schemaVersion"))) {
            throw error(ErrorCode.COMMON_INTERNAL);
        }
        Object rawSourceIds = rawResult.get("sourceIds");
        try {
            if (!(rawSourceIds instanceof List<?> values)
                    || !analysis.getSourceIds().equals(values.stream().map(String::valueOf).map(UUID::fromString).toList())) {
                throw error(ErrorCode.COMMON_INTERNAL);
            }
        } catch (IllegalArgumentException exception) {
            throw error(ErrorCode.COMMON_INTERNAL);
        }
        try {
            Map<String, Object> canonicalRequest = new LinkedHashMap<>();
            canonicalRequest.put("schemaVersion", CommonReferenceAnalysisTemporalContract.INPUT_VERSION);
            canonicalRequest.put("contractVersion", CommonReferenceAnalysisTemporalContract.INPUT_CONTRACT_VERSION);
            canonicalRequest.put("commonAnalysisId", analysis.getCommonAnalysisId());
            canonicalRequest.put("sourceIds", analysis.getSourceIds());
            canonicalRequest.put("leaves", submittedLeaves);
            canonicalRequest.put("workflowId", "persistence:" + analysis.getCommonAnalysisId());
            canonicalRequest.put("runId", "persistence");
            commonContractValidator.validateWorkflowInput(canonicalRequest);
            commonContractValidator.validateResult(rawResult, analysis.getSourceIds(), submittedLeaves);
        } catch (RuntimeException exception) {
            throw error(ErrorCode.COMMON_INTERNAL);
        }
        analysis.markPersisting();
        analysis.complete(new LinkedHashMap<>(rawResult));
        return response(analysis);
    }

    @Transactional
    public CommonReferenceAnalysisResponse recordFailure(UUID userId, UUID id, String failure) {
        CommonReferenceAnalysis analysis = ownedForUpdate(userId, id);
        if (analysis.getStatus() == CommonReferenceAnalysisStatus.COMPLETED
                || analysis.getStatus() == CommonReferenceAnalysisStatus.FAILED
                || analysis.getStatus() == CommonReferenceAnalysisStatus.EXPIRED) return response(analysis);
        if ("EXPIRED".equalsIgnoreCase(failure)) analysis.expire();
        else analysis.fail(parseFailure(failure));
        return response(analysis);
    }

    private void expand(UUID userId, Selection selection, int depth, Set<UUID> visiting,
                        List<UUID> sourceIds, List<SelectedLeaf> lineage) {
        if (depth > MAX_DEPTH) throw error(ErrorCode.COMMON_LINEAGE_DEPTH_EXCEEDED);
        switch (selection.type()) {
            case REFERENCE -> {
                ReferenceAnalysis analysis = referenceRepository.findByReferenceAnalysisIdAndUserId(selection.id(), userId)
                        .orElseThrow(() -> referenceRepository.existsById(selection.id())
                                ? error(ErrorCode.COMMON_ITEM_NOT_OWNED)
                                : error(ErrorCode.COMMON_ITEM_NOT_FOUND));
                if (!ReferenceAnalysis.CONTRACT_VERSION_V3.equals(analysis.getContractVersion())) throw error(ErrorCode.COMMON_LEAF_UNAVAILABLE);
                if (analysis.getStatus() != ReferenceAnalysisStatus.COMPLETED) throw error(ErrorCode.COMMON_SELECTION_NOT_COMPLETED);
                canonicalResultValidator.validate(analysis.getResultPayload(), analysis.getDurationSec());
                addLeaf(analysis.getSourceId(), selection, sourceIds, lineage);
            }
            case PROJECT -> {
                throw error(ErrorCode.COMMON_LEAF_UNAVAILABLE);
                /*
                Project project = projectRepository.findByProjectIdAndUserId(selection.id(), userId)
                        .orElseThrow(() -> projectRepository.existsById(selection.id())
                                ? error(ErrorCode.COMMON_ITEM_NOT_OWNED)
                                : error(ErrorCode.COMMON_ITEM_NOT_FOUND));
                if (project.getRetentionAnalysisId() == null) throw error(ErrorCode.COMMON_LEAF_UNAVAILABLE);
                BenchmarkAnalysis benchmark = benchmarkAnalysisRepository
                        .findByBenchmarkAnalysisIdAndProjectId(project.getRetentionAnalysisId(), project.getProjectId())
                        .filter(value -> value.getStatus() == BenchmarkAnalysisStatus.COMPLETED)
                        .orElseThrow(() -> error(ErrorCode.COMMON_SELECTION_NOT_COMPLETED));
                BenchmarkSubmission submission = benchmarkSubmissionRepository
                        .findByBenchmarkSubmissionIdAndProjectId(benchmark.getBenchmarkSubmissionId(), project.getProjectId())
                        .filter(value -> value.getStatus() == BenchmarkSubmissionStatus.COMPLETED)
                        .orElseThrow(() -> error(ErrorCode.COMMON_SELECTION_NOT_COMPLETED));
                ReferenceAnalysis normalized = leafNormalizer.normalizeProjectBenchmark(project, submission, benchmark, userId);
                addLeaf(normalized.getSourceId(), selection, sourceIds, lineage);*/
            }
            case COMMON -> {
                throw error(ErrorCode.COMMON_LEAF_UNAVAILABLE);
                /*
                if (!visiting.add(selection.id())) throw error(ErrorCode.COMMON_LINEAGE_CYCLE);
                CommonReferenceAnalysis common = commonRepository.findByCommonAnalysisIdAndUserId(selection.id(), userId)
                        .orElseThrow(() -> commonRepository.existsById(selection.id())
                                ? error(ErrorCode.COMMON_ITEM_NOT_OWNED)
                                : error(ErrorCode.COMMON_ITEM_NOT_FOUND));
                for (UUID sourceId : common.getSourceIds()) {
                    ReferenceAnalysis leaf = referenceRepository.findBySourceIdAndUserId(sourceId, userId)
                            .orElseThrow(() -> error(ErrorCode.COMMON_LEAF_UNAVAILABLE));
                    if (leaf.getStatus() != ReferenceAnalysisStatus.COMPLETED) throw error(ErrorCode.COMMON_SELECTION_NOT_COMPLETED);
                    addLeaf(leaf.getSourceId(), selection, sourceIds, lineage);
                }
                visiting.remove(selection.id());*/
            }
        }
    }

    private void addLeaf(UUID sourceId, Selection selection, List<UUID> sourceIds, List<SelectedLeaf> lineage) {
        if (!sourceIds.contains(sourceId)) {
            sourceIds.add(sourceId);
            lineage.add(new SelectedLeaf(sourceId, selection.type(), selection.id()));
        }
    }

    private List<Selection> parseSelections(List<CommonHistorySelection> items) {
        return items.stream().map(item -> {
            if (item == null || item.itemId() == null || !StringUtils.hasText(item.itemType())) throw error(ErrorCode.COMMON_SELECTION_EMPTY);
            try {
                return new Selection(HistoryItemType.valueOf(item.itemType().trim().toUpperCase()), item.itemId());
            } catch (IllegalArgumentException exception) {
                throw error(ErrorCode.COMMON_ITEM_NOT_FOUND);
            }
        }).toList();
    }

    private Map<String, Object> workflowInput(CommonReferenceAnalysis analysis, UUID userId, String plan,
                                              List<UUID> sourceIds, String requestHash) {
        List<Map<String, Object>> leaves = sourceIds.stream()
                .map(sourceId -> referenceRepository.findBySourceIdAndUserId(sourceId, userId)
                        .map(reference -> {
            try {
                if (!ReferenceAnalysis.CONTRACT_VERSION_V3.equals(reference.getContractVersion())) throw error(ErrorCode.COMMON_LEAF_UNAVAILABLE);
                canonicalResultValidator.validate(reference.getResultPayload(), reference.getDurationSec());
                            } catch (RuntimeException exception) {
                                throw error(ErrorCode.COMMON_LEAF_UNAVAILABLE);
                            }
                            Map<String, Object> source = new LinkedHashMap<>();
                            source.put("originalUrl", reference.getSourceUrl());
                            source.put("platform", reference.getPlatform());
                            source.put("durationSec", reference.getDurationSec());
                            source.put("platformVideoId", reference.getPlatformVideoId());
                            Map<String, Object> leaf = new LinkedHashMap<>();
                            leaf.put("referenceAnalysisId", reference.getReferenceAnalysisId());
                            leaf.put("sourceId", reference.getSourceId());
                            leaf.put("source", source);
                            leaf.put("result", reference.getResultPayload());
                            return leaf;
                        }).orElseThrow(() -> error(ErrorCode.COMMON_LEAF_UNAVAILABLE)))
                .toList();
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("schemaVersion", CommonReferenceAnalysisTemporalContract.WORKFLOW_INPUT_VERSION);
        input.put("contractVersion", requireV3(analysis));
        input.put("commonAnalysisId", analysis.getCommonAnalysisId());
        input.put("plan", plan);
        input.put("sourceIds", sourceIds);
        input.put("leaves", leaves);
        input.put("requestHash", requestHash);
        input.put("userId", userId);
        input.put("idempotencyKey", analysis.getIdempotencyKey());
        Map<String, Object> canonicalRequest = new LinkedHashMap<>();
        canonicalRequest.put("schemaVersion", CommonReferenceAnalysisTemporalContract.INPUT_VERSION);
        canonicalRequest.put("contractVersion", CommonReferenceAnalysisTemporalContract.INPUT_CONTRACT_VERSION);
        canonicalRequest.put("commonAnalysisId", analysis.getCommonAnalysisId());
        canonicalRequest.put("sourceIds", sourceIds);
        canonicalRequest.put("leaves", leaves);
        canonicalRequest.put("workflowId", CommonReferenceAnalysisTemporalContract.WORKFLOW_ID_PREFIX + analysis.getCommonAnalysisId());
        canonicalRequest.put("runId", "dispatch");
        try {
            commonContractValidator.validateWorkflowInput(canonicalRequest);
        } catch (RuntimeException exception) {
            throw error(ErrorCode.COMMON_LEAF_UNAVAILABLE);
        }
        return input;
    }

    private String requireV3(CommonReferenceAnalysis analysis) {
        if (!CommonReferenceAnalysis.CONTRACT_VERSION_V3.equals(analysis.getContractVersion())) {
            throw error(ErrorCode.COMMON_LEAF_UNAVAILABLE);
        }
        return analysis.getContractVersion();
    }

    private String requestHash(UUID userId, String key, List<CommonHistorySelection> items, List<UUID> sourceIds) {
        String canonical = userId + "|" + key + "|" + items.stream()
                .map(item -> item.itemType() + ":" + item.itemId()).reduce("", (a, b) -> a + "|" + b)
                + "|" + sourceIds;
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private CommonReferenceAnalysisResponse response(CommonReferenceAnalysis analysis) {
        return CommonReferenceAnalysisResponse.from(analysis, thumbnailAssembler.assemble(
                analysis.getUserId(), analysis.getCommonAnalysisId(), analysis.getSourceIds(), analysis.getStatus()));
    }

    private CommonReferenceAnalysis ownedForUpdate(UUID userId, UUID id) {
        return commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(id, userId)
                .orElseThrow(() -> error(ErrorCode.COMMON_ITEM_NOT_FOUND));
    }

    private String requireIdempotencyKey(String key) {
        if (!StringUtils.hasText(key) || key.trim().length() > 128 || key.trim().chars().anyMatch(value -> value >= 128)) {
            throw error(ErrorCode.COMMON_IDEMPOTENCY_KEY_REQUIRED);
        }
        return key.trim();
    }

    private boolean isPro(UUID userId) {
        return userRepository.findById(userId).map(user -> user.getMembership())
                .map(membership -> membership.getGrade() == com.java.bukae.user.entity.account.UserGrade.PRO
                        || membership.getGrade() == com.java.bukae.user.entity.account.UserGrade.PREMIUM)
                .orElse(false);
    }

    private com.java.bukae.project.entity.ReferenceFailure parseFailure(String value) {
        try { return com.java.bukae.project.entity.ReferenceFailure.valueOf(value); }
        catch (RuntimeException ignored) { return com.java.bukae.project.entity.ReferenceFailure.INTERNAL; }
    }

    private String trimToNull(String value) { return StringUtils.hasText(value) ? value.trim() : null; }
    private BusinessException error(ErrorCode code) { return new BusinessException(code); }
    private record Selection(HistoryItemType type, UUID id) { }
    private record SelectedLeaf(UUID sourceId, HistoryItemType selectedType, UUID selectedId) { }
}
