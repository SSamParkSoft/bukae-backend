package com.java.bukae.external.aliexpress.service;

import com.java.bukae.external.aliexpress.entity.AliCategory;
import com.java.bukae.external.aliexpress.repository.AliCategoryRepository;
import com.java.bukae.config.GeminiConfig;
import com.java.bukae.external.gemini.service.GeminiProcessor;
import com.java.bukae.external.gemini.service.GeminiShoppingClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Map;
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
    @Async("apiExecutor")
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

        int successCount = 0;
        int failCount = 0;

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
                    vectorStore.put(c.getCategoryId(), values);
                } else {
                    // Load existing from DB
                    String json = c.getVectorJson();
                    List<Float> values = objectMapper.readValue(json,
                            new com.fasterxml.jackson.core.type.TypeReference<List<Float>>() {
                            });
                    vectorStore.put(c.getCategoryId(), values);
                }
                successCount++;
            } catch (Exception e) {
                log.error("❌ [Vector] ID={} 벡터 로딩 실패: {}", c.getCategoryId(), e.getMessage());
                failCount++;
            }
        }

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
}
