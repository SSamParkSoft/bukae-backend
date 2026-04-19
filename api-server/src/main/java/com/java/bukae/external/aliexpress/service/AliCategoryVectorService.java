package com.java.bukae.external.aliexpress.service;

import com.java.bukae.external.aliexpress.entity.AliCategory;
import com.java.bukae.external.aliexpress.repository.AliCategoryRepository;
import com.java.bukae.config.GeminiConfig;
import com.java.bukae.external.gemini.service.GeminiProcessor;
import com.java.bukae.external.gemini.service.GeminiShoppingClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Service
public class AliCategoryVectorService {

    private final AliCategoryRepository aliCategoryRepository;
    private final GeminiShoppingClient geminiShoppingClient;
    private final GeminiProcessor geminiProcessor;

    // In-memory Vector Store
    // Key: CategoryId, Value: CreateEmbeddingResponse (embedding values)
    private final Map<Long, List<Float>> vectorStore = new ConcurrentHashMap<>();

    @Value("${aliexpress.category-vector-cache-path:${user.home}/.bukae/cache/ali-category-vectors.json}")
    private String vectorCachePath;

    public AliCategoryVectorService(
            AliCategoryRepository aliCategoryRepository,
            @Lazy GeminiShoppingClient geminiShoppingClient,
            GeminiProcessor geminiProcessor) {
        this.aliCategoryRepository = aliCategoryRepository;
        this.geminiShoppingClient = geminiShoppingClient;
        this.geminiProcessor = geminiProcessor;
        this.objectMapper = new com.fasterxml.jackson.databind.ObjectMapper();
    }

    @Autowired
    private com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    /**
     * 서버 시작 시 모든 카테고리에 대해 임베딩 벡터 적재
     * (임베딩이 없는 경우 생성 후 저장)
     */
    @Transactional
    public void loadVectors() {
        log.info("🚀 [Vector Service] 카테고리 벡터 로딩 시작 (DB Full Scan)...");
        List<AliCategory> allCategories = aliCategoryRepository.findAll();
        loadVectors(allCategories);
    }

    /**
     * [Overload] 이미 캐시된 리스트를 사용하여 로딩
     */
    @Transactional
    public void loadVectors(List<AliCategory> allCategories) {
        log.info("🚀 [Vector Service] 카테고리 벡터 로딩 ({}건)...", allCategories.size());
        if (loadVectorsFromFileCache(allCategories)) {
            return;
        }

        int successCount = 0;
        int failCount = 0;
        Map<Long, List<Float>> loadedVectors = new ConcurrentHashMap<>();

        for (AliCategory c : allCategories) {
            try {
                // 임베딩이 없거나, 다른 모델(예: 구형)로 생성된 경우 갱신
                // [Refactor] 상수로 비교하여 하드코딩 제거
                boolean wrongModel = !GeminiConfig.EMBEDDING_MODEL_ID.equals(c.getEmbeddingModelId());

                if (c.getVectorJson() == null || c.getVectorJson().isEmpty() || wrongModel) {
                    // Generate new embedding
                    String textToEmbed = c.getCategoryName(); // 단순 이름만 임베딩 (필요시 설명 추가)
                    var response = geminiShoppingClient.generateEmbedding(textToEmbed);

                    // Save to DB
                    List<Float> values = response.getEmbedding().getValues();
                    c.setVectorJson(objectMapper.writeValueAsString(values));
                    c.setEmbeddingModelId(GeminiConfig.EMBEDDING_MODEL_ID);
                    aliCategoryRepository.save(c);

                    // Load to Memory
                    loadedVectors.put(c.getCategoryId(), values);
                } else {
                    // Load existing from DB
                    String json = c.getVectorJson();
                    List<Float> values = objectMapper.readValue(json,
                            new com.fasterxml.jackson.core.type.TypeReference<List<Float>>() {
                            });
                    loadedVectors.put(c.getCategoryId(), values);
                }
                successCount++;
            } catch (Exception e) {
                log.error("❌ [Vector] ID={} 벡터 로딩 실패: {}", c.getCategoryId(), e.getMessage());
                failCount++;
            }
        }
        vectorStore.clear();
        vectorStore.putAll(loadedVectors);
        saveVectorsToFileCache(allCategories);

        log.info("✅ [Vector Service] 로딩 완료 (Success: {}, Fail: {}, Total Memory: {})",
                successCount, failCount, vectorStore.size());
    }

    public record ScoredCategoryResult(AliCategory category, double score) {
    }

    /**
     * [Overload] 텍스트 질의(Query Analysis) 단계에서 호출됨
     * 캐시된 카테고리 목록을 활용하여 검색합니다.
     */
    public List<ScoredCategoryResult> searchSimilarCategories(String query, int k, List<AliCategory> allCategoryCache) {
        // 1. 쿼리 임베딩
        var response = geminiShoppingClient.generateEmbedding(query);
        List<Float> queryVector = response.getEmbedding().getValues();

        // 2. 벡터 검색 수행
        return searchSimilarCategories(queryVector, k, allCategoryCache);
    }

    public List<ScoredCategoryResult> searchSimilarCategories(List<Float> queryVector, int topK,
            List<AliCategory> allCategoryCache) {
        if (vectorStore.isEmpty()) {
            log.warn("⚠️ [Vector] 벡터 스토어가 비어있어 검색 불가 -> 빈 결과 반환");
            return Collections.emptyList();
        }

        // 빠르게 조회하기 위해 Map 변환
        Map<Long, AliCategory> cacheMap = (allCategoryCache != null)
                ? allCategoryCache.stream().collect(Collectors.toMap(AliCategory::getCategoryId, c -> c, (a, b) -> a))
                : Collections.emptyMap();

        return vectorStore.entrySet().stream()
                .map(entry -> {
                    Long id = entry.getKey();
                    List<Float> vector = entry.getValue();
                    double similarity = geminiProcessor.calculateCosineSimilarity(queryVector, vector);

                    AliCategory cat = cacheMap.get(id);
                    // 캐시에 없으면(동기화 딜레이 등) DB 조회 or Skip. 여기선 Skip.
                    if (cat == null)
                        return null;

                    return new ScoredCategoryResult(cat, similarity);
                })
                .filter(result -> result != null)
                .sorted((r1, r2) -> Double.compare(r2.score(), r1.score())) // 내림차순
                .limit(topK)
                .collect(Collectors.toList());
    }

    @Transactional
    public void updateMissingVectors() {
        log.info("🔄 [Vector] 누락된 임베딩 벡터 업데이트 시작...");
        loadVectors(); // 재사용
    }

    @Transactional
    public void updateMissingVectors(List<AliCategory> allCategoryCache) {
        log.info("🔄 [Vector] 누락된 임베딩 벡터 업데이트 시작 ({}건)...", allCategoryCache.size());
        loadVectors(allCategoryCache);
    }

    private boolean loadVectorsFromFileCache(List<AliCategory> allCategories) {
        Path path = Path.of(vectorCachePath);
        if (!Files.isRegularFile(path)) {
            log.info("📁 [Vector Service] 파일 캐시 없음 -> DB 벡터 로딩으로 진행: {}", path);
            return false;
        }

        try {
            Map<String, Object> payload = objectMapper.readValue(
                    Files.readString(path, StandardCharsets.UTF_8),
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
                    });

            String modelId = String.valueOf(payload.getOrDefault("embeddingModelId", ""));
            if (!GeminiConfig.EMBEDDING_MODEL_ID.equals(modelId)) {
                log.info("♻️ [Vector Service] 파일 캐시 모델 불일치 -> 재생성 필요 (cache={}, current={})",
                        modelId, GeminiConfig.EMBEDDING_MODEL_ID);
                return false;
            }

            String expectedFingerprint = buildCategoryFingerprint(allCategories);
            String cachedFingerprint = String.valueOf(payload.getOrDefault("categoryFingerprint", ""));
            if (!expectedFingerprint.equals(cachedFingerprint)) {
                log.info("♻️ [Vector Service] 파일 캐시 category fingerprint 불일치 -> 재생성 필요");
                return false;
            }

            Map<String, Object> rawVectors = objectMapper.convertValue(
                    payload.get("vectors"),
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
                    });
            if (rawVectors == null || rawVectors.isEmpty()) {
                log.info("♻️ [Vector Service] 파일 캐시 벡터 없음 -> DB 벡터 로딩으로 진행");
                return false;
            }

            Set<Long> expectedIds = allCategories.stream()
                    .map(AliCategory::getCategoryId)
                    .collect(Collectors.toCollection(HashSet::new));
            if (rawVectors.size() < expectedIds.size()) {
                log.info("♻️ [Vector Service] 파일 캐시 누락 감지 -> 재생성 필요 (cache={}, expected={})",
                        rawVectors.size(), expectedIds.size());
                return false;
            }

            Map<Long, List<Float>> loadedVectors = new ConcurrentHashMap<>();
            for (Long categoryId : expectedIds) {
                Object rawVector = rawVectors.get(String.valueOf(categoryId));
                if (rawVector == null) {
                    log.info("♻️ [Vector Service] 파일 캐시 categoryId={} 누락 -> 재생성 필요", categoryId);
                    return false;
                }
                List<Float> vector = objectMapper.convertValue(
                        rawVector,
                        new com.fasterxml.jackson.core.type.TypeReference<List<Float>>() {
                        });
                if (vector == null || vector.isEmpty()) {
                    log.info("♻️ [Vector Service] 파일 캐시 categoryId={} 벡터 비어있음 -> 재생성 필요", categoryId);
                    return false;
                }
                loadedVectors.put(categoryId, vector);
            }

            vectorStore.clear();
            vectorStore.putAll(loadedVectors);
            log.info("⚡ [Vector Service] 파일 캐시 로딩 완료: path={}, model={}, vectors={}",
                    path, modelId, vectorStore.size());
            return true;
        } catch (Exception e) {
            log.warn("⚠️ [Vector Service] 파일 캐시 로딩 실패 -> DB 벡터 로딩으로 fallback: path={}, reason={}",
                    path, e.getMessage());
            return false;
        }
    }

    private void saveVectorsToFileCache(List<AliCategory> allCategories) {
        if (vectorStore.isEmpty()) {
            return;
        }

        Path path = Path.of(vectorCachePath);
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("schemaVersion", 1);
            payload.put("embeddingModelId", GeminiConfig.EMBEDDING_MODEL_ID);
            payload.put("categoryCount", allCategories.size());
            payload.put("categoryFingerprint", buildCategoryFingerprint(allCategories));
            payload.put("generatedAtEpochMillis", System.currentTimeMillis());
            payload.put("vectors", vectorStore.entrySet().stream()
                    .collect(Collectors.toMap(
                            entry -> String.valueOf(entry.getKey()),
                            Map.Entry::getValue,
                            (left, right) -> left,
                            LinkedHashMap::new)));

            objectMapper.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), payload);
            log.info("💾 [Vector Service] 파일 캐시 저장 완료: path={}, vectors={}", path, vectorStore.size());
        } catch (Exception e) {
            log.warn("⚠️ [Vector Service] 파일 캐시 저장 실패: path={}, reason={}", path, e.getMessage());
        }
    }

    private String buildCategoryFingerprint(List<AliCategory> allCategories) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            allCategories.stream()
                    .sorted((left, right) -> Long.compare(left.getCategoryId(), right.getCategoryId()))
                    .forEach(category -> {
                        updateDigest(digest, category.getCategoryId());
                        updateDigest(digest, category.getCategoryName());
                        updateDigest(digest, category.getParentCategoryId());
                        updateDigest(digest, category.getIsLeaf());
                    });
            byte[] hash = digest.digest();
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (byte value : hash) {
                builder.append(String.format("%02x", value));
            }
            return builder.toString();
        } catch (Exception e) {
            throw new IllegalStateException("카테고리 fingerprint 생성 실패", e);
        }
    }

    private void updateDigest(MessageDigest digest, Object value) {
        digest.update(String.valueOf(value).getBytes(StandardCharsets.UTF_8));
        digest.update((byte) '|');
    }
}
