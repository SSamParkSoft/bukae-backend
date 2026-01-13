package com.java.bukae.external.aliexpress.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.external.aliexpress.AliExpressClient;
import com.java.bukae.external.aliexpress.dto.AliCategoryDto;
import com.java.bukae.external.aliexpress.entity.AliCategory;
import com.java.bukae.external.aliexpress.repository.AliCategoryRepository;
import com.java.bukae.external.gemini.dto.GeminiEmbeddingRequest;
import com.java.bukae.external.gemini.service.GeminiProcessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AliCategoryService {

    private final AliExpressClient aliExpressClient;
    private final AliCategoryRepository aliCategoryRepository;
    private final GeminiProcessor geminiProcessor;
    private final org.springframework.core.env.Environment env;

    // [Vector Store] In-Memory Category Embeddings
    private List<CategoryEmbedding> categoryVectorStore;

    // Config
    private String geminiApiKey;
    private static final String EMBEDDING_MODEL_ID = "text-embedding-004";
    private static final String CACHE_FILE_PATH = "ali_category_vectors.json";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @org.springframework.beans.factory.annotation.Value("${gemini.api.key}")
    public void setGeminiApiKey(String geminiApiKey) {
        this.geminiApiKey = geminiApiKey;
    }

    // [성능 최적화] 전체 카테고리(Root + Sub)를 로컬 메모리에 상주시켜 검색 속도를 극대화합니다.
    private List<AliCategory> allCategoryCache;

    @PostConstruct
    public void init() {
        // [초기화 최적화] 이미 DB에 카테고리 데이터가 있다면, 무거운 API 동기화를 건너킵니다.
        long count = aliCategoryRepository.count();
        if (count > 0) {
            log.info("💾 [AliCategoryService] 기존 카테고리 데이터({}건)가 존재하여 API 동기화를 건너뛰고 캐시를 로드합니다.", count);
            refreshLocalCache();
            // [Vector Init] 캐시 로드 후 벡터 스토어 비동기 초기화 (파일 캐시 확인)
            new Thread(this::initializeVectorStore).start();
            return;
        }

        // [최초 실행] 데이터가 없으면 백그라운드에서 동기화 수행
        new Thread(() -> {
            log.info("🚀 [AliCategoryService] 초기 데이터 없음: 알리익스프레스 카테고리 심층 동기화(Root + Sub)를 시작합니다.");
            syncAllCategories();
            refreshLocalCache();
            initializeVectorStore(); // 동기화 후 벡터 생성 시도
        }).start();
    }

    /**
     * 루트 카테고리 목록 조회 (Memory In-Memory)
     */
    public List<AliCategory> findRootCategories() {
        if (allCategoryCache == null || allCategoryCache.isEmpty()) {
            refreshLocalCache();
        }
        return allCategoryCache.stream()
                .filter(c -> c.getParentCategoryId() == null || c.getParentCategoryId() == 0L)
                .collect(Collectors.toList());
    }

    /**
     * 프롬프트 입력을 위한 루트 카테고리 명칭 목록을 반환합니다.
     */
    public List<String> getRootCategoryNames() {
        return findRootCategories().stream()
                .map(AliCategory::getCategoryName)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * 특정 카테고리명(주로 루트)에 해당하는 카테고리와 그 하위 카테고리들의 ID 목록을 모두 반환합니다.
     * 1. 이름으로 카테고리 찾기 (Fuzzy Match)
     * 2. 해당 카테고리 ID + ParentID가 이것인 모든 자식 카테고리 ID 수집
     */
    public List<Long> getCategoryFamilyIds(String categoryName) {
        if (categoryName == null || categoryName.isBlank())
            return List.of();

        if (allCategoryCache == null || allCategoryCache.isEmpty()) {
            refreshLocalCache();
        }

        // 1. 이름 매칭 (띄어쓰기/대소문자 무시)
        String target = categoryName.trim().toLowerCase().replace(" ", "");

        AliCategory textMatch = allCategoryCache.stream()
                .filter(c -> c.getCategoryName().toLowerCase().replace(" ", "").equals(target))
                .findFirst()
                .orElse(null);

        if (textMatch == null) {
            // 정확한 매칭이 없으면 포함 여부로 재시도
            textMatch = allCategoryCache.stream()
                    .filter(c -> c.getCategoryName().toLowerCase().replace(" ", "").contains(target))
                    .findFirst()
                    .orElse(null);
        }

        if (textMatch == null)
            return List.of();

        Long parentId = textMatch.getCategoryId();

        // 3. [Noise Reduction] Sub-Category Expansion 제거
        // 사용자의 요청에 따라, 너무 많은 하위 카테고리가 포함되면 검색 품질(정확도)이 떨어지는 문제가 있어
        // 루트 카테고리 단 하나만 타겟팅하도록 변경합니다.
        return List.of(parentId);
    }

    /**
     * 키워드 기반 카테고리 검색 (Memory Search)
     * <p>
     * 사용자 검색어와 연관된 카테고리를 찾습니다. (서버 내부 검색)
     * </p>
     * 
     * @param keyword 사용자 검색 키워드 (예: "노트북", "캠핑")
     * @return 연관 카테고리 목록 (최대 20개)
     */
    public List<AliCategory> searchCategories(String keyword) {
        if (keyword == null || keyword.isBlank())
            return List.of();

        if (allCategoryCache == null || allCategoryCache.isEmpty()) {
            refreshLocalCache();
        }

        String target = keyword.trim().toLowerCase().replace(" ", "");

        return allCategoryCache.stream()
                .filter(c -> {
                    String name = c.getCategoryName().toLowerCase().replace(" ", "");
                    return name.contains(target) || target.contains(name);
                })
                .limit(20)
                .collect(Collectors.toList());
    }

    private synchronized void refreshLocalCache() {
        this.allCategoryCache = aliCategoryRepository.findAll();
        log.info("💾 [AliCategoryService] 로컬 캐시 갱신 완료: 총 {}개의 위계 카테고리가 메모리에 로드되었습니다.", allCategoryCache.size());
    }

    @Transactional
    public void syncAllCategories() {
        try {
            // 1. Root 카테고리 조회
            List<AliCategoryDto> rootDtos = aliExpressClient.fetchCategories(0L);

            if (rootDtos.isEmpty()) {
                log.warn("⚠️ [AliCategoryService] 동기화 경고: 루트 카테고리 조회 결과가 없습니다.");
                return;
            }

            // 2. Root 저장
            List<AliCategory> roots = rootDtos.stream()
                    .map(dto -> new AliCategory(dto.getCategory_id(), dto.getCategory_name(),
                            dto.getParent_category_id(), false))
                    .collect(Collectors.toList());
            aliCategoryRepository.saveAll(roots);

            // 3. 각 Root별 Sub 카테고리 상세 조회 (Deep Sync)
            for (AliCategory root : roots) {
                try {
                    List<AliCategoryDto> subDtos = aliExpressClient.fetchCategories(root.getCategoryId());
                    if (!subDtos.isEmpty()) {
                        List<AliCategory> subs = subDtos.stream()
                                .map(dto -> new AliCategory(dto.getCategory_id(), dto.getCategory_name(),
                                        dto.getParent_category_id(), true))
                                .collect(Collectors.toList());
                        aliCategoryRepository.saveAll(subs);
                        log.debug("   ↳ [Sub Sync] '{}' 하위 카테고리 {}개 동기화 완료", root.getCategoryName(), subs.size());
                    }
                    // API Rate Limit 조절을 위한 미세한 대기
                    Thread.sleep(100);
                } catch (Exception e) {
                    log.warn("   ⚠️ [Sub Sync Fail] '{}' 하위 조회 실패: {}", root.getCategoryName(), e.getMessage());
                }
            }

            log.info("✅ [AliCategoryService] 심층 동기화 완료!");

            // [Vector Init] 동기화 후 임베딩 생성 (비동기)
            new Thread(this::initializeVectorStore).start();

        } catch (Exception e) {
            log.error("❌ [AliCategoryService] 동기화 실패: {}", e.getMessage(), e);
        }
    }

    /**
     * [Vector Store] 카테고리 임베딩 초기화
     * - 1. 로컬 캐시 파일 확인 -> 있으면 로드 (0ms)
     * - 2. 없으면 API 호출 -> 생성 후 파일 저장
     */
    private void initializeVectorStore() {
        if (allCategoryCache == null || allCategoryCache.isEmpty()) {
            refreshLocalCache();
        }

        if (categoryVectorStore != null && !categoryVectorStore.isEmpty()) {
            return;
        }

        // 1. Try Load from File Cache
        if (loadVectorCache()) {
            return;
        }

        // 2. Fallback: Generate from API
        log.info("🧬 [Vector Init] 카테고리 589개에 대한 임베딩 생성을 시작합니다... (Model: {})", EMBEDDING_MODEL_ID);
        List<CategoryEmbedding> embeddings = new java.util.ArrayList<>();
        int count = 0;

        for (AliCategory category : allCategoryCache) {
            try {
                // 1. Semantic String 생성 (예: "가전제품 > 주방가전 > 에어프라이어")
                String semanticText = buildSemanticString(category);

                // 2. 임베딩 API 호출
                List<Float> vector = fetchEmbedding(semanticText);

                embeddings.add(new CategoryEmbedding(category.getCategoryId(), semanticText, vector));
                count++;

                if (count % 50 == 0) {
                    log.info("   ... 진행률: {}/{}", count, allCategoryCache.size());
                    Thread.sleep(1000); // Rate Limit 방지
                }
            } catch (Exception e) {
                log.warn("   ⚠️ [Vector Fail] ID {} 임베딩 실패: {}", category.getCategoryId(), e.getMessage());
            }
        }

        this.categoryVectorStore = embeddings;
        log.info("✅ [Vector Init] 임베딩 생성 완료: 총 {}개 벡터 로드됨.", categoryVectorStore.size());

        // 3. Save to File Cache
        saveVectorCache();
    }

    private boolean loadVectorCache() {
        try {
            File cacheFile = new File(CACHE_FILE_PATH);
            if (!cacheFile.exists())
                return false;

            List<CategoryEmbedding> loaded = objectMapper.readValue(cacheFile,
                    new TypeReference<List<CategoryEmbedding>>() {
                    });

            if (loaded != null && !loaded.isEmpty()) {
                this.categoryVectorStore = loaded;
                log.info("🚀 [Vector Cache] 로컬 파일에서 임베딩 {}개를 즉시 로드했습니다.", loaded.size());
                return true;
            }
        } catch (Exception e) {
            log.warn("⚠️ [Vector Cache] 로드 실패 (재생성 진행): {}", e.getMessage());
        }
        return false;
    }

    private void saveVectorCache() {
        try {
            File cacheFile = new File(CACHE_FILE_PATH);
            objectMapper.writeValue(cacheFile, this.categoryVectorStore);
            log.info("💾 [Vector Cache] 임베딩 데이터를 로컬 파일에 저장했습니다: {}", CACHE_FILE_PATH);
        } catch (Exception e) {
            log.warn("⚠️ [Vector Cache] 저장 실패: {}", e.getMessage());
        }
    }

    private String buildSemanticString(AliCategory category) {
        StringBuilder sb = new StringBuilder();
        sb.append(category.getCategoryName());

        // 상위 카테고리 정보가 있다면 추가 (문맥 보강)
        // 예: "가전 > 주방가전 > 에어프라이어"
        if (category.getParentCategoryId() != null && category.getParentCategoryId() > 0) {
            allCategoryCache.stream()
                    .filter(p -> p.getCategoryId().equals(category.getParentCategoryId()))
                    .findFirst()
                    .ifPresent(parent -> sb.insert(0, parent.getCategoryName() + " > "));
        }
        return sb.toString();
    }

    private List<Float> fetchEmbedding(String text) {
        String url = "https://generativelanguage.googleapis.com/v1beta/models/" + EMBEDDING_MODEL_ID + ":embedContent";

        GeminiEmbeddingRequest request = GeminiEmbeddingRequest.builder()
                .model("models/" + EMBEDDING_MODEL_ID)
                .content(GeminiEmbeddingRequest.Content.fromText(text))
                .build();

        var response = geminiProcessor.generateEmbedding(request, geminiApiKey, url);
        return response.getEmbedding().getValues();
    }

    /**
     * [Vector Search] 사용자 쿼리와 가장 유사한 Top-K 카테고리를 반환합니다.
     * <p>
     * 코사인 유사도(Cosine Similarity)를 계산하여 가장 연관성이 높은 카테고리를 추출합니다.
     * </p>
     * 
     * @param query 사용자 자연어 쿼리
     * @param k     반환할 후보 개수 (Top-K)
     * @return 유사도 순으로 정렬된 카테고리 리스트
     */
    public List<AliCategory> searchSimilarCategories(String query, int k) {
        if (categoryVectorStore == null || categoryVectorStore.isEmpty()) {
            log.warn("⚠️ [Vector Search] 벡터 스토어가 초기화되지 않았습니다. (Keyword 검색으로 대체)");
            return searchCategories(query); // Fallback
        }

        try {
            // 1. Query Embedding
            List<Float> queryVector = fetchEmbedding(query);

            // 2. Cosine Similarity Calculation & Sort
            return categoryVectorStore.stream()
                    .sorted((c1, c2) -> Double.compare(cosineSimilarity(queryVector, c2.vector),
                            cosineSimilarity(queryVector, c1.vector))) // Descending
                    .limit(k)
                    .map(ce -> findCategoryById(ce.categoryId))
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("❌ [Vector Search] 검색 실패: {}", e.getMessage());
            return searchCategories(query); // Fallback
        }
    }

    private AliCategory findCategoryById(Long id) {
        return allCategoryCache.stream().filter(c -> c.getCategoryId().equals(id)).findFirst().orElse(null);
    }

    /**
     * 두 벡터 간의 코사인 유사도를 계산합니다.
     * 결과값은 -1.0 ~ 1.0 사이이며, 1.0에 가까울수록 유사합니다.
     */
    private double cosineSimilarity(List<Float> v1, List<Float> v2) {
        if (v1.size() != v2.size())
            return 0.0;

        double dotProduct = 0.0;
        double normA = 0.0;
        double normB = 0.0;

        for (int i = 0; i < v1.size(); i++) {
            dotProduct += v1.get(i) * v2.get(i);
            normA += Math.pow(v1.get(i), 2);
            normB += Math.pow(v2.get(i), 2);
        }

        if (normA == 0 || normB == 0)
            return 0.0;
        return dotProduct / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    /**
     * 벡터 스토어용 내부 레코드 (Public for Jackson Serialization)
     */
    public record CategoryEmbedding(Long categoryId, String text, List<Float> vector) {
    }
}
