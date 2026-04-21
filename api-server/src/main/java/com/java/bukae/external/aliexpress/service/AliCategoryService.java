package com.java.bukae.external.aliexpress.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.external.aliexpress.entity.AliCategory;
import com.java.bukae.external.aliexpress.repository.AliCategoryRepository;
import com.java.bukae.external.aliexpress.service.AliCategoryVectorService.ScoredCategoryResult;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * <h2>알리익스프레스 카테고리 서비스 (Facade)</h2>
 * <p>
 * 카테고리 도메인의 진입점 역할을 수행하며, 세부적인 기능은 각 전담 서비스에 위임합니다.
 * <br>
 * <b>핵심 기능:</b>
 * <ul>
 * <li>카테고리 캐시 관리 (In-Memory)</li>
 * <li>동기화, 메타데이터 생성, 벡터 검색의 오케스트레이션</li>
 * <li>기본적인 조회 및 필터링 로직</li>
 * </ul>
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AliCategoryService {

    // Sub-Services
    private final AliCategorySyncService syncService;
    private final AliCategoryMetadataService metadataService;
    private final AliCategoryVectorService vectorService;
    private final AliCategoryVectorAsyncLoader aliCategoryVectorAsyncLoader;

    // Repository
    private final AliCategoryRepository aliCategoryRepository;
    private final ObjectMapper objectMapper;

    // 전체 카테고리(Root + Sub)를 로컬 메모리에 캐싱하여 계층 구조 조회 시 DB 부하를 제거합니다.
    private volatile List<AliCategory> allCategoryCache;

    // 초기화 플래그
    private final AtomicBoolean isInitializing = new AtomicBoolean(false);

    @Value("${aliexpress.category-cache-path:${user.home}/.bukae/cache/ali-categories.json}")
    private String categoryCachePath;

    /**
     * 서비스 초기화 (애플리케이션 구동 시 실행)
     * 1. DB 데이터 존재 여부 확인 및 최초 동기화
     * 2. 로컬 캐시 로드
     * 3. 백그라운드 스레드에서 벡터 스토어 로드
     */
    @PostConstruct
    public void init() {
        if (!isInitializing.compareAndSet(false, true)) {
            log.warn("⚠️ [AliCategoryService] 초기화가 이미 진행 중이므로 중복 실행을 건너뜁니다.");
            return;
        }

        if (loadLocalCacheFromFile()) {
            aliCategoryVectorAsyncLoader.loadVectorsAsync(allCategoryCache);
            return;
        }

        // 1. 초기 데이터 확인 및 동기화 (SyncService 위임)
        long count = aliCategoryRepository.count();
        if (count == 0) {
            log.info("🚀 [시작] 초기 데이터가 없습니다. 알리익스프레스 카테고리 목록 동기화를 시작합니다.");
            syncService.syncAllCategories();
        } else {
            log.info("✅ [시작] 기존 카테고리 데이터({}건)가 존재합니다.", count);
        }

        // 2. 로컬 캐시 로드
        refreshLocalCache();

        // 3. 벡터 스토어 비동기 로드 (VectorService 위임 - @Async로 동작)
        aliCategoryVectorAsyncLoader.loadVectorsAsync(allCategoryCache);
    }

    /**
     * 캐시 데이터를 최신화합니다.
     */
    // 가상 스레드 Pinning 방지를 위한 Lock (synchronized 대체)
    private final java.util.concurrent.locks.ReentrantLock lock = new java.util.concurrent.locks.ReentrantLock();

    /**
     * 캐시 데이터를 최신화합니다.
     * <p>
     * <b>[Virtual Thread Pinning 방지]</b><br>
     * synchronized는 가상 스레드를 Carrier 스레드에 고정(Pinning)시키므로,
     * I/O나 긴 작업을 포함할 수 있는 구간에는 ReentrantLock을 사용해야 합니다.
     * </p>
     */
    public void refreshLocalCache() {
        lock.lock();
        try {
            this.allCategoryCache = aliCategoryRepository.findAll();
            saveLocalCacheToFile(this.allCategoryCache);
            log.info("💾 [AliCategoryService] 로컬 캐시 갱신 완료: 총 {}개의 카테고리가 메모리에 로드되었습니다.", allCategoryCache.size());
        } finally {
            lock.unlock();
        }
    }

    private void ensureLocalCacheLoaded() {
        List<AliCategory> snapshot = allCategoryCache;
        if (snapshot != null && !snapshot.isEmpty()) {
            return;
        }
        if (loadLocalCacheFromFile()) {
            return;
        }
        refreshLocalCache();
    }

    private boolean loadLocalCacheFromFile() {
        Path path = Path.of(categoryCachePath);
        if (!Files.isRegularFile(path)) {
            return false;
        }

        try {
            CategoryCachePayload payload = objectMapper.readValue(
                    Files.readString(path, StandardCharsets.UTF_8),
                    CategoryCachePayload.class);

            if (payload == null || payload.categories() == null || payload.categories().isEmpty()) {
                throw new IllegalStateException("파일 캐시가 비어 있습니다: " + path);
            }

            this.allCategoryCache = payload.categories().stream()
                    .map(CachedAliCategory::toEntity)
                    .collect(Collectors.toList());
            log.info("⚡ [AliCategoryService] 파일 캐시 로딩 완료: path={}, categories={}", path, allCategoryCache.size());
            return true;
        } catch (Exception e) {
            throw new IllegalStateException(
                    "AliCategory 파일 캐시가 존재하지만 로딩에 실패했습니다. DB fallback 없이 중단합니다. path="
                            + path + ", reason=" + e.getMessage(),
                    e);
        }
    }

    private void saveLocalCacheToFile(List<AliCategory> categories) {
        if (categories == null || categories.isEmpty()) {
            return;
        }

        Path path = Path.of(categoryCachePath);
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }

            CategoryCachePayload payload = new CategoryCachePayload(
                    1,
                    categories.size(),
                    System.currentTimeMillis(),
                    categories.stream()
                            .map(CachedAliCategory::fromEntity)
                            .collect(Collectors.toList()));

            objectMapper.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), payload);
            log.info("💾 [AliCategoryService] 파일 캐시 저장 완료: path={}, categories={}", path, categories.size());
        } catch (Exception e) {
            log.warn("⚠️ [AliCategoryService] 파일 캐시 저장 실패: path={}, reason={}", path, e.getMessage());
        }
    }

    /**
     * 루트(최상위) 카테고리 목록을 조회합니다. (In-Memory)
     */
    public List<AliCategory> findRootCategories() {
        ensureLocalCacheLoaded();
        return allCategoryCache.stream()
                .filter(c -> c.getParentCategoryId() == null || c.getParentCategoryId() == 0L)
                .collect(Collectors.toList());
    }

    /**
     * 프롬프트 생성을 위한 루트 카테고리 명칭 목록을 반환합니다.
     */
    public List<String> getRootCategoryNames() {
        return findRootCategories().stream()
                .map(AliCategory::getCategoryName)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * 특정 카테고리명(Fuzzy Match)에 해당하는 카테고리 ID를 반환합니다.
     */
    public List<Long> getCategoryFamilyIds(String categoryName) {
        if (categoryName == null || categoryName.isBlank())
            return List.of();

        ensureLocalCacheLoaded();

        String target = categoryName.trim().toLowerCase().replace(" ", "");

        AliCategory textMatch = allCategoryCache.stream()
                .filter(c -> c.getCategoryName().toLowerCase().replace(" ", "").equals(target))
                .findFirst()
                .orElse(null);

        if (textMatch == null) {
            textMatch = allCategoryCache.stream()
                    .filter(c -> c.getCategoryName().toLowerCase().replace(" ", "").contains(target))
                    .findFirst()
                    .orElse(null);
        }

        if (textMatch == null)
            return List.of();

        return List.of(textMatch.getCategoryId());
    }

    /**
     * 키워드 기반 단순 카테고리 검색 (In-Memory Filtering)
     */
    public List<AliCategory> searchCategories(String keyword) {
        if (keyword == null || keyword.isBlank())
            return List.of();

        ensureLocalCacheLoaded();

        String target = keyword.trim().toLowerCase().replace(" ", "");

        return allCategoryCache.stream()
                .filter(c -> {
                    String name = c.getCategoryName().toLowerCase().replace(" ", "");
                    return name.contains(target) || target.contains(name);
                })
                .limit(20)
                .collect(Collectors.toList());
    }

    /**
     * 알리익스프레스 API로부터 전체 카테고리 트리를 동기화합니다.
     */
    public void syncAllCategories() {
        syncService.syncAllCategories();
        refreshLocalCache();
    }

    /**
     * <b>[데이터 강화 배치]</b><br>
     * 메타데이터 생성 및 벡터 임베딩 생성을 순차적으로 수행합니다.
     * <p>
     * AsyncConfig에 정의된 apiExecutor 스레드 풀에서 비동기로 실행됩니다.
     * </p>
     */
    @org.springframework.scheduling.annotation.Async("apiExecutor")
    public void startBatchEnrichment() {
        ensureLocalCacheLoaded();

        // 1. 메타데이터(번역/설명) 보강
        List<AliCategory> metadataUpdated = metadataService.updateMissingMetadata(allCategoryCache);

        // 변경사항이 있으면 캐시 갱신
        if (!metadataUpdated.isEmpty()) {
            refreshLocalCache();
        }

        // 2. 벡터 데이터 보강 (메타데이터가 생긴 항목들에 대해 벡터 생성)
        // 캐시가 갱신되었으므로 최신 데이터로 전달
        vectorService.updateMissingVectors(allCategoryCache);

        // 3. 벡터 스토어 리로드 (메모리에 백터 반영)
        // (DB에는 저장되었으나 메모리 Store에는 반영 안 됐을 수 있음)
        // 효율을 위해 refreshLocalCache() 한 번 더 호출 후 loadVectors 호출
        refreshLocalCache();
        vectorService.loadVectors(allCategoryCache);
    }

    /**
     * <b>[벡터 검색]</b><br>
     * 사용자 쿼리와 유사한 카테고리를 추천합니다.
     */
    public List<ScoredCategoryResult> searchSimilarCategories(String query, int k) {
        // 벡터 검색 시 텍스트 매핑 등을 위해 현재 캐시 필요
        ensureLocalCacheLoaded();

        List<ScoredCategoryResult> results = vectorService.searchSimilarCategories(query, k, allCategoryCache);

        if (results.isEmpty()) {
            // 벡터 검색 실패/미준비 시 단순 검색으로 대체
            log.warn("⚠️ [AliCategoryService] 벡터 검색 결과 없음, 단순 검색으로 대체합니다.");
            return searchCategories(query).stream()
                    .map(c -> new ScoredCategoryResult(c, 0.0))
                    .collect(Collectors.toList());
        }
        return results;
    }

    /**
     * 특정 카테고리의 최상위(Root) 부모 ID를 추적하여 반환합니다.
     */
    public Long getRootCategoryId(Long categoryId) {
        List<AliCategory> snapshot = allCategoryCache;
        if (snapshot == null || categoryId == null)
            return null;

        Long currentId = categoryId;
        int safetyLoop = 0;

        while (safetyLoop++ < 10) {
            AliCategory current = findCategoryById(currentId);
            if (current == null)
                return currentId;

            if (current.getParentCategoryId() == null || current.getParentCategoryId() == 0L) {
                return current.getCategoryId();
            }
            currentId = current.getParentCategoryId();
        }
        return currentId;
    }

    private AliCategory findCategoryById(Long id) {
        List<AliCategory> snapshot = allCategoryCache;
        if (snapshot == null)
            return null;
        return snapshot.stream().filter(c -> c.getCategoryId().equals(id)).findFirst().orElse(null);
    }

    private record CategoryCachePayload(
            int schemaVersion,
            int categoryCount,
            long generatedAtEpochMillis,
            List<CachedAliCategory> categories) {
    }

    private record CachedAliCategory(
            Long categoryId,
            String categoryName,
            String categoryNameKo,
            Long parentCategoryId,
            Boolean isLeaf,
            String descriptionKo,
            String examplesKo,
            String vectorJson,
            String embeddingModelId) {
        static CachedAliCategory fromEntity(AliCategory category) {
            return new CachedAliCategory(
                    category.getCategoryId(),
                    category.getCategoryName(),
                    category.getCategoryNameKo(),
                    category.getParentCategoryId(),
                    category.getIsLeaf(),
                    category.getDescriptionKo(),
                    category.getExamplesKo(),
                    category.getVectorJson(),
                    category.getEmbeddingModelId());
        }

        AliCategory toEntity() {
            AliCategory category = new AliCategory(
                    categoryId,
                    categoryName,
                    parentCategoryId,
                    isLeaf != null ? isLeaf : Boolean.FALSE);
            category.setCategoryNameKo(categoryNameKo);
            category.setDescriptionKo(descriptionKo);
            category.setExamplesKo(examplesKo);
            category.setVectorJson(vectorJson);
            category.setEmbeddingModelId(embeddingModelId);
            return category;
        }
    }
}
