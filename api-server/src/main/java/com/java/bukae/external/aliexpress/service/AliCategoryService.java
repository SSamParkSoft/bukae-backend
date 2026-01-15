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

        // [Startup Phase 1] 데이터 존재 여부 확인
        long count = aliCategoryRepository.count();
        if (count == 0) {
            log.info("� [Startup] 초기 데이터가 없습니다. 알리익스프레스 카테고리 목록만 동기화합니다.");
            // 1-1. 카테고리 구조만 가져옴 (Translation / Embedding은 스킵)
            syncAllCategories();
        } else {
            log.info("� [Startup] 기존 카테고리 데이터({}건)가 존재합니다.", count);
        }

        // [Startup Phase 2] 로컬 캐시 로드
        refreshLocalCache();

        // [Startup Phase 3] 저장된 벡터 로드 (생성 X)
        // 백그라운드 스레드에서 기존에 생성된 벡터만 메모리로 올립니다.
        initThread = new Thread(this::loadVectorsFromCache);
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

            // [Refactor] Startup 시에는 벡터 생성을 하지 않음. (Batch로 이관)
            // new Thread(this::initializeVectorStore).start();

        } catch (Exception e) {
            log.error("❌ [AliCategoryService] 동기화 실패: {}", e.getMessage(), e);
        }
    }

    // [Blacklist] Vector Search 품질을 저하시키는 불량 카테고리 키워드 (Broad Match)
    private static final List<String> BLACKLIST_KEYWORDS = List.of(
            "test", "link", "payment", "deposit", "vip", "sample", "postage", "shipping cost", "difference",
            "uncategorized", "temporary", "placeholder", "admin only");

    // [Blacklist] 정확히 일치하거나 구체적인 구문일 때만 제외 (Exact/Phrase Match)
    // "Special"이나 "Other"는 유효한 카테고리(예: Special Occasion Dresses, Other Furniture)가
    // 많으므로 조심해야 함.
    private static final List<String> BLACKLIST_PHRASES = List.of(
            "special category", "other category", "size chart", "testing only", "do not buy");

    /**
     * [Vector Store] 저장된 벡터 로드 (생성 로직 제거됨)
     * - 오직 DB에 저장된 JSON을 파싱하여 메모리에 로드하는 역할만 수행합니다.
     * - 벡터가 없어도 생성하지 않습니다. (Batch 실행 필요)
     */
    private void loadVectorsFromCache() {
        if (!vectorInitializing.compareAndSet(false, true)) {
            log.warn("⚠️ [Vector Load] 이미 로드 작업이 진행 중입니다.");
            return;
        }

        try {
            if (allCategoryCache == null || allCategoryCache.isEmpty()) {
                refreshLocalCache();
            }

            List<AliCategory> cacheSnapshot = allCategoryCache;
            log.info("🧬 [Vector Load] 저장된 임베딩 로드를 시작합니다. (대상: {}건)", cacheSnapshot.size());

            List<CategoryEmbedding> embeddings = new java.util.ArrayList<>();
            int loadedCount = 0;
            int missingCount = 0;

            for (AliCategory category : cacheSnapshot) {
                // Blacklist 등 필터링 로직은 유지하거나, 이미 저장된 것만 로드하므로 생략 가능하나
                // 메모리 낭비 방지를 위해 체크할 수 있습니다. 여기서는 있는 대로 로드합니다.

                if (category.getVectorJson() == null || category.getVectorJson().isBlank()) {
                    missingCount++;
                    continue;
                }

                try {
                    List<Float> vector = objectMapper.readValue(category.getVectorJson(),
                            new TypeReference<List<Float>>() {
                            });

                    // In-Memory Store에 추가
                    // (텍스트는 검색 결과 표시에 쓰이므로 그때그때 조합하거나, DB값 사용)
                    String text = buildSemanticString(category);
                    embeddings.add(new CategoryEmbedding(category.getCategoryId(), text, vector));
                    loadedCount++;
                } catch (Exception e) {
                    log.warn("   ⚠️ [Load Fail] ID {}: {}", category.getCategoryId(), e.getMessage());
                }
            }

            this.categoryVectorStore = embeddings;
            log.info("✅ [Vector Load] 임베딩 로드 완료. (로드됨: {}, 없음: {}) -> '없음'이 많다면 배치를 실행하세요.",
                    loadedCount, missingCount);

        } finally {
            vectorInitializing.set(false);
        }
    }

    private String buildSemanticString(AliCategory category) {
        StringBuilder sb = new StringBuilder();

        // 1. 기본 정보 (영문 | 한글)
        sb.append(category.getCategoryName());
        if (category.getCategoryNameKo() != null && !category.getCategoryNameKo().isBlank()) {
            sb.append(" | ").append(category.getCategoryNameKo());
        }

        // 2. [Semantic Enrichment] 설명 추가 (가장 중요)
        if (category.getDescriptionKo() != null && !category.getDescriptionKo().isBlank()) {
            sb.append(" - ").append(category.getDescriptionKo());
        }

        // 3. [Context] 예시 키워드 추가
        if (category.getExamplesKo() != null && !category.getExamplesKo().isBlank()) {
            sb.append(" (Examples: ").append(category.getExamplesKo()).append(")");
        }

        // 4. 상위 카테고리 문맥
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
     * [Refactored Batch] 통합 데이터 강화 배치
     * 1. 한국어 번역 (CategoryNameKo)
     * 2. 설명/예시 생성 (Description/Examples)
     * 3. 임베딩 생성 (VectorJson)
     * 
     * 이 모든 과정을 순차적으로 수행하여 DB를 완성합니다.
     */
    public void startBatchEnrichment() {
        if (!vectorInitializing.compareAndSet(false, true)) {
            log.warn("⚠️ [Batch] 다른 작업(초기화/배치)이 진행 중입니다.");
            return;
        }

        try {
            if (allCategoryCache == null || allCategoryCache.isEmpty()) {
                refreshLocalCache();
            }

            // 대상: 무언가 하나라도 부족한 친구들 (번역X or 설명X or 벡터X or 모델구형)
            List<AliCategory> targets = allCategoryCache.stream()
                    .filter(c -> {
                        boolean needTrans = c.getCategoryNameKo() == null || c.getCategoryNameKo().isBlank();
                        boolean needMeta = c.getDescriptionKo() == null || c.getDescriptionKo().isBlank();
                        boolean needVector = c.getVectorJson() == null || c.getVectorJson().isBlank()
                                || !EMBEDDING_MODEL_ID.equals(c.getEmbeddingModelId());

                        // 블랙리스트 체크
                        String lower = c.getCategoryName().toLowerCase();
                        boolean isBlacklisted = BLACKLIST_KEYWORDS.stream().anyMatch(lower::contains)
                                || BLACKLIST_PHRASES.stream().anyMatch(lower::contains);

                        return !isBlacklisted && (needTrans || needMeta || needVector);
                    })
                    .collect(Collectors.toList());

            log.info("🤖 [Batch Enrichment] 데이터 강화 작업을 시작합니다. 대상: {}건", targets.size());

            int count = 0;
            List<AliCategory> buffer = new java.util.ArrayList<>();

            for (AliCategory category : targets) {
                try {
                    boolean isUpdated = false;

                    // 1. 번역 (Translation)
                    if (category.getCategoryNameKo() == null || category.getCategoryNameKo().isBlank()) {
                        String translated = translateCategoryName(category.getCategoryName());
                        category.setCategoryNameKo(translated);
                        isUpdated = true;
                        Thread.sleep(500); // Rate Limit
                    }

                    // 2. 메타데이터 (Metadata)
                    if (category.getDescriptionKo() == null || category.getDescriptionKo().isBlank()) {
                        String parentContext = "";
                        if (category.getParentCategoryId() != null && category.getParentCategoryId() > 0) {
                            AliCategory parent = findCategoryById(category.getParentCategoryId());
                            if (parent != null) {
                                parentContext = " (Parent: " + parent.getCategoryName() + ")";
                            }
                        }

                        String prompt = """
                                You are an E-commerce Category Manager.
                                Refine the category metadata for semantic search.

                                Category: "%s"%s

                                1. descriptionKo: Write a concise definition of what products belong here in Korean (1 sentence).
                                2. examplesKo: List 3-5 representative product keywords in Korean.

                                Output JSON:
                                {
                                  "descriptionKo": "...",
                                  "examplesKo": "..."
                                }
                                """
                                .formatted(category.getCategoryName(), parentContext);

                        String jsonText = callGeminiMetadata(prompt);
                        var node = objectMapper.readTree(geminiProcessor.extractJsonObject(jsonText));

                        if (node.has("descriptionKo"))
                            category.setDescriptionKo(node.get("descriptionKo").asText());
                        if (node.has("examplesKo"))
                            category.setExamplesKo(node.get("examplesKo").asText());
                        isUpdated = true;
                        Thread.sleep(1500); // Rate Limit
                    }

                    // 3. 임베딩 (Embedding) 확인 및 생성
                    // (위에서 번역이나 메타가 바뀌었으면 무조건 재생성해야 함)
                    boolean needVector = category.getVectorJson() == null || isUpdated
                            || !EMBEDDING_MODEL_ID.equals(category.getEmbeddingModelId());

                    if (needVector) {
                        String semanticText = buildSemanticString(category);
                        List<Float> vector = fetchEmbedding(semanticText, "RETRIEVAL_DOCUMENT");
                        category.setVectorJson(objectMapper.writeValueAsString(vector));
                        category.setEmbeddingModelId(EMBEDDING_MODEL_ID);
                        isUpdated = true;
                        Thread.sleep(500); // Rate Limit
                    }

                    if (isUpdated) {
                        buffer.add(category);
                        count++;
                    }

                    // Batch Save (10 items)
                    if (buffer.size() >= 10) {
                        aliCategoryRepository.saveAll(buffer);
                        buffer.clear();
                        log.info("   ... [Batch] 진행률: {}/{}", count, targets.size());
                    }

                } catch (Exception e) {
                    log.warn("   ⚠️ [Batch Fail] ID {}: {}", category.getCategoryId(), e.getMessage());
                }
            }
            // 잔여 저장
            if (!buffer.isEmpty()) {
                aliCategoryRepository.saveAll(buffer);
            }

            // 작업 완료 후 메모리 리로드
            log.info("✅ [Batch] 데이터 강화 완료. 메모리에 벡터를 로드합니다.");
            loadVectorsFromCache(); // 변경된 사항 즉시 반영

        } finally {
            vectorInitializing.set(false);
        }
    }

    private String callGeminiMetadata(String prompt) {
        // Simple helper for metadata generation
        com.java.bukae.external.gemini.dto.GeminiRequest request = com.java.bukae.external.gemini.dto.GeminiRequest
                .builder()
                .contents(List.of(
                        com.java.bukae.external.gemini.dto.GeminiRequest.Content.builder()
                                .parts(List.of(com.java.bukae.external.gemini.dto.GeminiRequest.Part.fromText(prompt)))
                                .build()))
                .generationConfig(com.java.bukae.external.gemini.dto.GeminiRequest.GenerationConfig.builder()
                        .responseMimeType("application/json")
                        .temperature(0.1f) // [Fixed] 낮을수록 구조화된 출력에 유리
                        .build())
                .build();

        var response = geminiProcessor.sendRequest(request, geminiApiKey,
                "https://generativelanguage.googleapis.com/v1beta/models/" + geminiModelId + ":generateContent",
                "Metadata Gen");

        return response.getCandidates().get(0).getContent().getParts().get(0).getText();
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
     * @return 유사도 순으로 정렬된 카테고리 결과 리스트 (점수 포함)
     */
    public List<ScoredCategoryResult> searchSimilarCategories(String query, int k) {
        // Local Snapshot for thread safety
        List<CategoryEmbedding> storeSnapshot = categoryVectorStore;

        if (storeSnapshot == null || storeSnapshot.isEmpty()) {
            log.warn("⚠️ [Vector Search] 벡터 스토어가 초기화되지 않았습니다. (Keyword 검색으로 대체)");
            // Fallback: 키워드 검색 결과를 점수 0으로 반환
            return searchCategories(query).stream()
                    .map(c -> new ScoredCategoryResult(c, 0.0))
                    .collect(Collectors.toList());
        }

        try {
            // 1. Query Embedding
            // [Optimized] Query Task Type 사용
            List<Float> queryVector = fetchEmbedding(query, "RETRIEVAL_QUERY");

            // 2. Cosine Similarity Calculation & Sort
            // [Local Record] 점수 계산용 임시 객체
            record ScoredEmbedding(CategoryEmbedding embedding, double score) {
            }

            List<ScoredEmbedding> allScores = storeSnapshot.stream()
                    .map(ce -> new ScoredEmbedding(ce, cosineSimilarity(queryVector, ce.vector)))
                    .collect(Collectors.toList());

            // [Debug] Golf specific check
            allScores.stream()
                    .filter(sc -> sc.embedding.categoryId() == 100005360L)
                    .findFirst()
                    .ifPresent(sc -> log.warn("⛳️ [Target Trace] Golf(100005360) Score: {}",
                            String.format("%.4f", sc.score)));

            List<ScoredEmbedding> topK = allScores.stream()
                    .sorted((s1, s2) -> Double.compare(s2.score, s1.score)) // Descending
                    .limit(k)
                    .collect(Collectors.toList());

            // [Debug Log] Top-K Scores
            if (log.isDebugEnabled()) {
                log.debug("🔎 [Vector Search Trace] Query: '{}'", query);
                for (ScoredEmbedding sc : topK) {
                    AliCategory c = findCategoryById(sc.embedding.categoryId());
                    if (c != null) {
                        log.debug("   - [Score: {}] {} ({})", String.format("%.4f", sc.score), c.getCategoryName(),
                                c.getCategoryId());
                    }
                }
            }

            return topK.stream()
                    .map(sc -> {
                        AliCategory c = findCategoryById(sc.embedding.categoryId());
                        return c != null ? new ScoredCategoryResult(c, sc.score) : null;
                    })
                    .filter(java.util.Objects::nonNull)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("❌ [Vector Search] 검색 실패: {}", e.getMessage());
            // Fallback
            return searchCategories(query).stream()
                    .map(c -> new ScoredCategoryResult(c, 0.0))
                    .collect(Collectors.toList());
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

    /**
     * [New] 스코어 포함 검색 결과
     */
    public record ScoredCategoryResult(AliCategory category, double score) {
    }
}
