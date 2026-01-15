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

    // [Vector Store] In-Memory Category Embeddings (Runtime Optimization)
    // DB의 JSON을 파싱하여 메모리에 들고 있습니다.
    private volatile List<CategoryEmbedding> categoryVectorStore;

    // Config
    private String geminiApiKey;
    private static final String EMBEDDING_MODEL_ID = "gemini-embedding-001";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @org.springframework.beans.factory.annotation.Value("${gemini.api.key}")
    public void setGeminiApiKey(String geminiApiKey) {
        this.geminiApiKey = geminiApiKey;
    }

    private String geminiModelId;

    @org.springframework.beans.factory.annotation.Value("${gemini.model.id}")
    public void setGeminiModelId(String geminiModelId) {
        this.geminiModelId = geminiModelId;
    }

    // [성능 최적화] 전체 카테고리(Root + Sub)를 로컬 메모리에 상주시켜 검색 속도를 극대화합니다.
    private volatile List<AliCategory> allCategoryCache;

    private final java.util.concurrent.atomic.AtomicBoolean vectorInitializing = new java.util.concurrent.atomic.AtomicBoolean(
            false);

    private final java.util.concurrent.atomic.AtomicBoolean isInitializing = new java.util.concurrent.atomic.AtomicBoolean(
            false);
    private Thread initThread;

    @PostConstruct
    public void init() {
        // [중복 실행 방지] 혹시 모를 컨텍스트 리프레시나 다중 호출 방지
        if (!isInitializing.compareAndSet(false, true)) {
            log.warn("⚠️ [AliCategoryService] 초기화가 이미 진행 중입니다. 중복 실행을 건너뜁니다.");
            return;
        }

        // [초기화 최적화] 이미 DB에 카테고리 데이터가 있다면, 무거운 API 동기화를 건너킵니다.
        long count = aliCategoryRepository.count();
        if (count > 0) {
            log.info("💾 [AliCategoryService] 기존 카테고리 데이터({}건)가 존재하여 API 동기화를 건너뛰고 캐시를 로드합니다.", count);
            refreshLocalCache();
            // [Vector Init] 캐시 로드 후 벡터 스토어 비동기 초기화
            initThread = new Thread(this::initializeVectorStore);
            initThread.start();
            return;
        }

        // [최초 실행] 데이터가 없으면 백그라운드에서 동기화 수행
        initThread = new Thread(() -> {
            log.info("🚀 [AliCategoryService] 초기 데이터 없음: 알리익스프레스 카테고리 심층 동기화(Root + Sub)를 시작합니다.");
            syncAllCategories();
            refreshLocalCache();
            initializeVectorStore(); // 동기화 후 벡터 생성 시도
        });
        initThread.start();
    }

    @jakarta.annotation.PreDestroy
    public void cleanUp() {
        if (initThread != null && initThread.isAlive()) {
            log.warn("🛑 [AliCategoryService] 컨텍스트 종료 감지: 실행 중인 초기화 스레드를 중단합니다.");
            initThread.interrupt();
        }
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
            // [Optimization] API가 parent_category_id를 무시하고 루트 목록을 반환하는 경우(버그/정책변경),
            // 무한 반복을 방지하기 위해 첫 번째 Iteration에서 검증합니다.
            boolean isApiBroken = false;

            for (AliCategory root : roots) {
                if (isApiBroken)
                    break;

                try {
                    List<AliCategoryDto> subDtos = aliExpressClient.fetchCategories(root.getCategoryId());
                    if (!subDtos.isEmpty()) {
                        // [Self-Check] 하위 카테고리 목록에 '자기 자신(Root)'이 포함되어 있다면,
                        // 이는 API가 필터링 없이 전체 목록을 반환했다는 뜻입니다. -> 중단
                        boolean isSelfIncluded = subDtos.stream()
                                .anyMatch(d -> d.getCategory_id().equals(root.getCategoryId()));

                        if (isSelfIncluded) {
                            log.warn(
                                    "⚠️ [AliCategoryService] API가 하위 카테고리 대신 전체 목록을 반환하고 있습니다. 심층 동기화를 중단합니다. (Speed-Up)");
                            isApiBroken = true;
                            continue;
                        }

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

    // [Blacklist] Vector Search 품질을 저하시키는 불량 카테고리 키워드 (Broad Match)
    private static final List<String> BLACKLIST_KEYWORDS = List.of(
            "test", "link", "payment", "deposit", "vip", "fee", "sample", "postage", "shipping cost", "difference");

    // [Blacklist] 정확히 일치하거나 구체적인 구문일 때만 제외 (Exact/Phrase Match)
    // "Special"이나 "Other"는 유효한 카테고리(예: Special Occasion Dresses, Other Furniture)가
    // 많으므로 조심해야 함.
    private static final List<String> BLACKLIST_PHRASES = List.of(
            "special category", "other category", "size chart", "testing only", "do not buy");

    /**
     * [Vector Store] 카테고리 임베딩 초기화
     * - 1. DB(Memory Cache)에 벡터가 있으면 로드
     * - 2. 없으면 API 호출 -> 생성 후 DB 저장
     */
    private void initializeVectorStore() {
        if (!vectorInitializing.compareAndSet(false, true)) {
            log.warn("⚠️ [Vector Init] 이미 초기화가 진행 중입니다. 중복 실행을 건너뛰니다.");
            return;
        }

        try {
            if (allCategoryCache == null || allCategoryCache.isEmpty()) {
                refreshLocalCache();
            }

            // Snapshot for thread safety
            List<AliCategory> cacheSnapshot = allCategoryCache;
            log.info("🧬 [Vector Init] 벡터 초기화 작업을 시작합니다. (대상: {}건)", cacheSnapshot.size());

            List<CategoryEmbedding> embeddings = new java.util.ArrayList<>();
            List<AliCategory> updatedCategories = new java.util.ArrayList<>();
            int generatedCount = 0;
            int skippedCount = 0;

            for (AliCategory category : cacheSnapshot) {
                String lowerName = category.getCategoryName().toLowerCase();

                // [Blacklist Filter 1] Broad Keywords (단어 포함 시 아웃)
                boolean isBlacklisted = BLACKLIST_KEYWORDS.stream().anyMatch(lowerName::contains);

                // [Blacklist Filter 2] Specific Phrases (구체적 구문 포함 시 아웃)
                if (!isBlacklisted) {
                    isBlacklisted = BLACKLIST_PHRASES.stream().anyMatch(lowerName::contains);
                }

                if (isBlacklisted) {
                    // log.debug(" 🚫 [Blacklist] ID {} ('{}') 제외됨", category.getCategoryId(),
                    // category.getCategoryName());
                    skippedCount++;
                    continue;
                }

                try {
                    List<Float> vector;

                    // [Dual-Language Embedding Strategy]
                    boolean newlyTranslated = false;

                    // [Versioning Check] 모델 변경 감지
                    boolean isModelChanged = !EMBEDDING_MODEL_ID.equals(category.getEmbeddingModelId());

                    // 1. Check & Perform Translation (One-time)
                    if (category.getCategoryNameKo() == null || category.getCategoryNameKo().isBlank()) {
                        String translated = translateCategoryName(category.getCategoryName());
                        category.setCategoryNameKo(translated);
                        updatedCategories.add(category); // DB 업데이트 예약
                        newlyTranslated = true; // [Flag] 번역이 되었으니 벡터도 갱신 필요
                        log.debug("   🌏 [Trans] '{}' -> '{}'", category.getCategoryName(), translated);

                        // 번역 API 호출 후 잠시 대기 (Rate Limit)
                        Thread.sleep(200);
                    }

                    // 2. Generate Vector
                    // (벡터가 이미 있어도, 방금 번역이 수행되었다면(newlyTranslated) 벡터를 재생성해야 의미가 반영됨)
                    // (모델이 변경되었다면(isModelChanged) 벡터를 재생성해야 함)
                    if (category.getVectorJson() == null || category.getVectorJson().isBlank() || newlyTranslated
                            || isModelChanged) {
                        // 3. Fallback: Generate from API
                        String semanticText = buildSemanticString(category); // 이제 한국어 포함됨
                        // [Optimized] Indexing Task Type 사용
                        vector = fetchEmbedding(semanticText, "RETRIEVAL_DOCUMENT");

                        // DB Update 준비
                        category.setVectorJson(objectMapper.writeValueAsString(vector));
                        category.setEmbeddingModelId(EMBEDDING_MODEL_ID); // 버전 갱신

                        if (!updatedCategories.contains(category)) {
                            updatedCategories.add(category);
                        }
                        generatedCount++;

                        if (generatedCount % 10 == 0) {
                            log.info("   ... 임베딩(Dual-Lang/Versioning) 생성 진행률: {} (DB 저장 대기)", generatedCount);
                            Thread.sleep(500); // Rate Limit
                        }
                    } else {
                        // 이미 벡터가 있다면 파싱
                        vector = objectMapper.readValue(category.getVectorJson(), new TypeReference<List<Float>>() {
                        });
                    }

                    // In-Memory Store에 추가
                    String text = buildSemanticString(category);
                    embeddings.add(new CategoryEmbedding(category.getCategoryId(), text, vector));

                } catch (Exception e) {
                    log.warn("   ⚠️ [Vector Init Error] ID {} 처리 실패: {}", category.getCategoryId(), e.getMessage());
                }
            }

            // Batch Update DB
            if (!updatedCategories.isEmpty()) {
                log.info("💾 [Vector Init] 새로 생성된 임베딩 {}건을 DB에 일괄 저장합니다...", updatedCategories.size());
                aliCategoryRepository.saveAll(updatedCategories);
            }

            this.categoryVectorStore = embeddings;
            log.info("✅ [Vector Init] 벡터 스토어 초기화 완료: 총 {}개 로드됨. (블랙리스트 제외: {}건)", categoryVectorStore.size(),
                    skippedCount);
        } finally {
            vectorInitializing.set(false);
        }
    }

    private String buildSemanticString(AliCategory category) {
        StringBuilder sb = new StringBuilder();
        sb.append(category.getCategoryName());

        // [Dual-Language] 한글 명칭이 있으면 병기 (예: "Golf | 골프")
        if (category.getCategoryNameKo() != null && !category.getCategoryNameKo().isBlank()) {
            sb.append(" | ").append(category.getCategoryNameKo());
        }

        // 상위 카테고리 정보가 있다면 추가 (문맥 보강)
        // 예: "가전 > 주방가전 > 에어프라이어 | Air Fryer"
        if (category.getParentCategoryId() != null && category.getParentCategoryId() > 0) {
            allCategoryCache.stream()
                    .filter(p -> p.getCategoryId().equals(category.getParentCategoryId()))
                    .findFirst()
                    .ifPresent(parent -> {
                        String parentName = parent.getCategoryName();
                        if (parent.getCategoryNameKo() != null) {
                            parentName += " (" + parent.getCategoryNameKo() + ")";
                        }
                        sb.insert(0, parentName + " > ");
                    });
        }
        return sb.toString();
    }

    /**
     * Gemini를 사용하여 영어 카테고리명을 한국어로 번역합니다.
     */
    private String translateCategoryName(String enName) {
        try {
            // [Minimal Prompt] : JSON 오버헤드 없이 Plain Text로 요청
            String prompt = String.format(
                    "Translate the following e-commerce category name into Korean naturally. Output ONLY the Korean word.\n\nInput: %s\nOutput:",
                    enName);

            com.java.bukae.external.gemini.dto.GeminiRequest request = com.java.bukae.external.gemini.dto.GeminiRequest
                    .builder()
                    .contents(java.util.List.of(
                            com.java.bukae.external.gemini.dto.GeminiRequest.Content.builder()
                                    .parts(java.util.List
                                            .of(com.java.bukae.external.gemini.dto.GeminiRequest.Part.fromText(prompt)))
                                    .build()))
                    .build();

            var response = geminiProcessor.sendRequest(request, geminiApiKey,
                    "https://generativelanguage.googleapis.com/v1beta/models/" + geminiModelId + ":generateContent",
                    "Category Translation");

            if (response != null && !response.getCandidates().isEmpty()) {
                String text = response.getCandidates().get(0).getContent().getParts().get(0).getText().trim();
                return text.replace("Input:", "").replace("Output:", "").trim(); // 혹시 모를 노이즈 제거
            }
        } catch (Exception e) {
            log.warn("⚠️ [Translation Fail] '{}' 번역 실패: {}", enName, e.getMessage());
        }
        return enName; // 실패 시 원문 반환
    }

    private List<Float> fetchEmbedding(String text, String taskType) {
        String url = "https://generativelanguage.googleapis.com/v1beta/models/" + EMBEDDING_MODEL_ID + ":embedContent";

        GeminiEmbeddingRequest request = GeminiEmbeddingRequest.builder()
                .model("models/" + EMBEDDING_MODEL_ID)
                .content(GeminiEmbeddingRequest.Content.fromText(text))
                .taskType(taskType)
                .outputDimensionality(768) // 차원 명시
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
        // Local Snapshot for thread safety
        List<CategoryEmbedding> storeSnapshot = categoryVectorStore;

        if (storeSnapshot == null || storeSnapshot.isEmpty()) {
            log.warn("⚠️ [Vector Search] 벡터 스토어가 초기화되지 않았습니다. (Keyword 검색으로 대체)");
            return searchCategories(query); // Fallback
        }

        try {
            // 1. Query Embedding
            // [Optimized] Query Task Type 사용
            List<Float> queryVector = fetchEmbedding(query, "RETRIEVAL_QUERY");

            // 2. Cosine Similarity Calculation & Sort
            // [Local Record] 점수 계산용 임시 객체
            record ScoredCategory(CategoryEmbedding embedding, double score) {
            }

            List<ScoredCategory> allScores = storeSnapshot.stream()
                    .map(ce -> new ScoredCategory(ce, cosineSimilarity(queryVector, ce.vector)))
                    .collect(Collectors.toList());

            // [Debug] Golf specific check
            allScores.stream()
                    .filter(sc -> sc.embedding.categoryId() == 100005360L)
                    .findFirst()
                    .ifPresent(sc -> log.warn("⛳️ [Target Trace] Golf(100005360) Score: {}",
                            String.format("%.4f", sc.score)));

            List<ScoredCategory> results = allScores.stream()
                    .sorted((s1, s2) -> Double.compare(s2.score, s1.score)) // Descending
                    .limit(k)
                    .collect(Collectors.toList());

            // [Debug Log] Top-K Scores
            if (log.isDebugEnabled()) {
                log.debug("🔎 [Vector Search Trace] Query: '{}'", query);
                for (ScoredCategory sc : results) {
                    AliCategory c = findCategoryById(sc.embedding.categoryId());
                    if (c != null) {
                        log.debug("   - [Score: {}] {} ({})", String.format("%.4f", sc.score), c.getCategoryName(),
                                c.getCategoryId());
                    }
                }
            }

            return results.stream()
                    .map(sc -> findCategoryById(sc.embedding.categoryId()))
                    .filter(java.util.Objects::nonNull)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("❌ [Vector Search] 검색 실패: {}", e.getMessage());
            return searchCategories(query); // Fallback
        }
    }

    private AliCategory findCategoryById(Long id) {
        List<AliCategory> snapshot = allCategoryCache;
        if (snapshot == null)
            return null;
        return snapshot.stream().filter(c -> c.getCategoryId().equals(id)).findFirst().orElse(null);
    }

    /**
     * 카테고리 ID를 입력받아 그 카테고리의 최상위(Root) 카테고리 ID를 반환합니다.
     */
    public Long getRootCategoryId(Long categoryId) {
        List<AliCategory> snapshot = allCategoryCache;
        if (snapshot == null || categoryId == null)
            return null;

        Long currentId = categoryId;
        int safetyLoop = 0;

        while (safetyLoop++ < 10) { // 무한루프 방지
            AliCategory current = findCategoryById(currentId);
            if (current == null)
                return currentId; // 없으면 자기 자신 반환

            // 부모가 없거나 0이면 루트
            if (current.getParentCategoryId() == null || current.getParentCategoryId() == 0L) {
                return current.getCategoryId();
            }
            currentId = current.getParentCategoryId();
        }
        return currentId;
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
