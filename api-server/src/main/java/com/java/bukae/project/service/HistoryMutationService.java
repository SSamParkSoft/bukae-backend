package com.java.bukae.project.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.HistoryBatchMutationRequest;
import com.java.bukae.project.dto.request.HistoryMutationRequest;
import com.java.bukae.project.dto.request.HistoryMutationSelection;
import com.java.bukae.project.dto.response.HistoryMutationBatchResponse;
import com.java.bukae.project.dto.response.HistoryMutationItemResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.HistoryMutationOperation;
import com.java.bukae.project.entity.HistoryVisibility;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceCategory;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.HistoryMutationOperationRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceCategoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class HistoryMutationService {

    private final ProjectRepository projectRepository;
    private final ReferenceAnalysisRepository referenceAnalysisRepository;
    private final CommonReferenceAnalysisRepository commonReferenceAnalysisRepository;
    private final ReferenceCategoryRepository referenceCategoryRepository;
    private final HistoryMutationOperationRepository operationRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public HistoryMutationItemResponse mutateSingle(
            UUID userId,
            String itemType,
            String itemId,
            HistoryMutationRequest request,
            String rawIdempotencyKey
    ) {
        String key = requireIdempotencyKey(rawIdempotencyKey);
        ItemRef ref = parseRef(itemType, itemId);
        String title = normalizeTitle(request != null ? request.title() : null);
        HistoryVisibility visibility = parseVisibility(request != null ? request.visibility() : null);
        boolean memoProvided = request != null && request.memo() != null;
        String memo = memoProvided ? normalizeMemo(request.memo()) : null;
        boolean categoriesProvided = request != null && request.categoryIds() != null;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("method", "PATCH");
        payload.put("path", "/api/v1/history/items/" + ref.itemType + "/" + ref.itemId);
        payload.put("itemType", ref.itemType);
        payload.put("itemId", ref.itemId.toString());
        payload.put("title", title);
        payload.put("visibility", visibility != null ? visibility.name() : null);
        if (memoProvided) payload.put("memo", memo);
        if (categoriesProvided) payload.put("categoryIds", request.categoryIds());
        String hash = hash(userId, payload);
        HistoryMutationOperation existing = operationRepository.findForUpdate(userId, key).orElse(null);
        if (existing != null) {
            ensureSameRequest(existing, hash);
            return objectMapper.convertValue(existing.getResponsePayload(), HistoryMutationItemResponse.class);
        }

        HistoryMutationOperation operation = operationRepository.save(
                HistoryMutationOperation.create(userId, key, "SINGLE_ITEM", hash, payload));
        HistoryMutationItemResponse response = apply(
                ref, userId, title, visibility, memoProvided, memo, categoriesProvided,
                categoriesProvided ? request.categoryIds() : List.of());
        operation.recordResponse(objectMapper.convertValue(response, Map.class));
        operationRepository.save(operation);
        return response;
    }

    @Transactional
    public HistoryMutationBatchResponse mutateBatch(
            UUID userId,
            HistoryBatchMutationRequest request,
            String rawIdempotencyKey
    ) {
        String key = requireIdempotencyKey(rawIdempotencyKey);
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new BusinessException(ErrorCode.HISTORY_MUTATION_EMPTY);
        }
        if (request.items().size() > 20) {
            throw new BusinessException(ErrorCode.HISTORY_BATCH_LIMIT_EXCEEDED);
        }
        HistoryVisibility visibility = parseVisibility(request.visibility());
        if (visibility == null) {
            throw new BusinessException(ErrorCode.HISTORY_VISIBILITY_INVALID);
        }
        List<ItemRef> refs = request.items().stream().map(item -> parseRef(
                item != null ? item.itemType() : null,
                item != null ? item.itemId() : null)).toList();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("method", "PATCH");
        payload.put("path", "/api/v1/history/items");
        payload.put("visibility", visibility.name());
        payload.put("items", refs.stream().map(ref -> Map.of(
                "itemType", ref.itemType,
                "itemId", ref.itemId.toString())).toList());
        String hash = hash(userId, payload);
        HistoryMutationOperation existing = operationRepository.findForUpdate(userId, key).orElse(null);
        if (existing != null) {
            ensureSameRequest(existing, hash);
            return objectMapper.convertValue(existing.getResponsePayload(), HistoryMutationBatchResponse.class);
        }

        HistoryMutationOperation operation = operationRepository.save(
                HistoryMutationOperation.create(userId, key, "BATCH", hash, payload));
        List<HistoryMutationItemResponse> items = new ArrayList<>();
        for (ItemRef ref : refs) {
            items.add(apply(ref, userId, null, visibility, false, null, false, List.of()));
        }
        HistoryMutationBatchResponse response = new HistoryMutationBatchResponse(List.copyOf(items), List.of());
        operation.recordResponse(objectMapper.convertValue(response, Map.class));
        operationRepository.save(operation);
        return response;
    }

    private HistoryMutationItemResponse apply(
            ItemRef ref,
            UUID userId,
            String title,
            HistoryVisibility visibility,
            boolean memoProvided,
            String memo,
            boolean categoriesProvided,
            List<UUID> categoryIds
    ) {
        return switch (ref.itemType) {
            case "PROJECT" -> {
                Project project = projectRepository.findByProjectIdAndUserIdForUpdate(ref.itemId, userId)
                        .orElseThrow(() -> new BusinessException(ErrorCode.HISTORY_ITEM_NOT_FOUND));
                if (title != null) project.updateTitle(title);
                if (visibility != null) project.updateHistoryVisibility(visibility);
                if (memoProvided) project.updateMemo(memo);
                if (categoriesProvided) project.replaceReferenceCategories(ownedCategories(userId, categoryIds));
                projectRepository.save(project);
                yield new HistoryMutationItemResponse("PROJECT", ref.itemId, project.getHistoryVisibility(),
                        project.getStatus().name(), project.getTitle());
            }
            case "REFERENCE" -> {
                ReferenceAnalysis analysis = referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(ref.itemId, userId)
                        .orElseThrow(() -> new BusinessException(ErrorCode.HISTORY_ITEM_NOT_FOUND));
                if (title != null) analysis.updateTitle(title);
                if (visibility != null) analysis.updateHistoryVisibility(visibility);
                if (memoProvided) analysis.updateMemo(memo);
                if (categoriesProvided) analysis.replaceCategories(ownedCategories(userId, categoryIds));
                referenceAnalysisRepository.save(analysis);
                yield new HistoryMutationItemResponse("REFERENCE", ref.itemId, analysis.getHistoryVisibility(),
                        analysis.getStatus().name(), analysis.getTitle());
            }
            case "COMMON" -> {
                CommonReferenceAnalysis analysis = commonReferenceAnalysisRepository.findByCommonAnalysisIdAndUserIdForUpdate(ref.itemId, userId)
                        .orElseThrow(() -> new BusinessException(ErrorCode.HISTORY_ITEM_NOT_FOUND));
                if (title != null) analysis.updateTitle(title);
                if (visibility != null) analysis.updateHistoryVisibility(visibility);
                if (memoProvided) analysis.updateMemo(memo);
                if (categoriesProvided) analysis.replaceCategories(ownedCategories(userId, categoryIds));
                commonReferenceAnalysisRepository.save(analysis);
                yield new HistoryMutationItemResponse("COMMON", ref.itemId, analysis.getHistoryVisibility(),
                        analysis.getStatus().name(), analysis.getTitle());
            }
            default -> throw new BusinessException(ErrorCode.HISTORY_ITEM_TYPE_INVALID);
        };
    }

    private ItemRef parseRef(String rawType, String rawId) {
        if (!StringUtils.hasText(rawType)) {
            throw new BusinessException(ErrorCode.HISTORY_ITEM_TYPE_INVALID);
        }
        String itemType = rawType.trim().toUpperCase();
        if (!itemType.equals("PROJECT") && !itemType.equals("REFERENCE") && !itemType.equals("COMMON")) {
            throw new BusinessException(ErrorCode.HISTORY_ITEM_TYPE_INVALID);
        }
        if (!StringUtils.hasText(rawId)) {
            throw new BusinessException(ErrorCode.HISTORY_ITEM_ID_INVALID);
        }
        try {
            return new ItemRef(itemType, UUID.fromString(rawId.trim()));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.HISTORY_ITEM_ID_INVALID);
        }
    }

    private String normalizeTitle(String rawTitle) {
        if (rawTitle == null) return null;
        String title = rawTitle.trim();
        if (title.isEmpty() || title.length() > 200) {
            throw new BusinessException(ErrorCode.HISTORY_TITLE_INVALID);
        }
        return title;
    }

    private String normalizeMemo(String rawMemo) {
        String memo = rawMemo.trim();
        if (memo.length() > 1000) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "history memo는 최대 1000자여야 합니다.");
        }
        return memo.isEmpty() ? null : memo;
    }

    private Set<ReferenceCategory> ownedCategories(UUID userId, List<UUID> categoryIds) {
        if (categoryIds.size() > 10 || new LinkedHashSet<>(categoryIds).size() != categoryIds.size()
                || categoryIds.stream().anyMatch(java.util.Objects::isNull)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "categoryIds는 중복 없이 최대 10개여야 합니다.");
        }
        LinkedHashSet<ReferenceCategory> categories = new LinkedHashSet<>();
        for (UUID categoryId : categoryIds) {
            categories.add(referenceCategoryRepository.findByCategoryIdAndUserId(categoryId, userId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "category를 찾을 수 없습니다.")));
        }
        return categories;
    }

    private HistoryVisibility parseVisibility(String rawVisibility) {
        if (rawVisibility == null) return null;
        try {
            return HistoryVisibility.valueOf(rawVisibility.trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.HISTORY_VISIBILITY_INVALID);
        }
    }

    private String requireIdempotencyKey(String rawKey) {
        if (!StringUtils.hasText(rawKey)) {
            throw new BusinessException(ErrorCode.HISTORY_IDEMPOTENCY_KEY_REQUIRED);
        }
        String key = rawKey.trim();
        byte[] bytes = key.getBytes(StandardCharsets.US_ASCII);
        if (key.isEmpty() || bytes.length < 1 || bytes.length > 128
                || !key.equals(new String(bytes, StandardCharsets.US_ASCII))) {
            throw new BusinessException(ErrorCode.HISTORY_IDEMPOTENCY_KEY_REQUIRED);
        }
        return key;
    }

    private void ensureSameRequest(HistoryMutationOperation existing, String hash) {
        if (!hash.equals(existing.getRequestHash())) {
            throw new BusinessException(ErrorCode.HISTORY_IDEMPOTENCY_KEY_REUSED);
        }
    }

    private String hash(UUID userId, Map<String, Object> payload) {
        try {
            ObjectMapper canonicalMapper = objectMapper.copy()
                    .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
            Map<String, Object> canonical = new LinkedHashMap<>();
            canonical.put("userId", userId.toString());
            canonical.putAll(payload);
            byte[] bytes = canonicalMapper.writeValueAsBytes(canonical);
            return hex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception exception) {
            throw new IllegalStateException("history mutation request hash를 생성할 수 없습니다.", exception);
        }
    }

    private String hex(byte[] bytes) {
        StringBuilder value = new StringBuilder(bytes.length * 2);
        for (byte item : bytes) value.append(String.format("%02x", item));
        return value.toString();
    }

    private record ItemRef(String itemType, UUID itemId) {
    }
}
