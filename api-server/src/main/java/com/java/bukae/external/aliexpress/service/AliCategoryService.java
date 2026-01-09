package com.java.bukae.external.aliexpress.service;

import com.java.bukae.external.aliexpress.AliExpressClient;
import com.java.bukae.external.aliexpress.dto.AliCategoryDto;
import com.java.bukae.external.aliexpress.entity.AliCategory;
import com.java.bukae.external.aliexpress.repository.AliCategoryRepository;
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

    // [성능 최적화] 전체 카테고리(Root + Sub)를 로컬 메모리에 상주시켜 검색 속도를 극대화합니다.
    private List<AliCategory> allCategoryCache;

    @PostConstruct
    public void init() {
        // [초기화 최적화] 이미 DB에 카테고리 데이터가 있다면, 무거운 API 동기화를 건너뜁니다.
        long count = aliCategoryRepository.count();
        if (count > 0) {
            log.info("💾 [AliCategoryService] 기존 카테고리 데이터({}건)가 존재하여 API 동기화를 건너뛰고 캐시를 로드합니다.", count);
            refreshLocalCache();
            return;
        }

        // [최초 실행] 데이터가 없으면 백그라운드에서 동기화 수행
        new Thread(() -> {
            log.info("🚀 [AliCategoryService] 초기 데이터 없음: 알리익스프레스 카테고리 심층 동기화(Root + Sub)를 시작합니다.");
            syncAllCategories();
            refreshLocalCache();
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

        // 2. 자식찾기 (1 depth only for now based on Ali structure)
        List<Long> familyIds = new java.util.ArrayList<>();
        familyIds.add(parentId);

        List<Long> childIds = allCategoryCache.stream()
                .filter(c -> c.getParentCategoryId() != null && c.getParentCategoryId().equals(parentId))
                .map(AliCategory::getCategoryId)
                .collect(Collectors.toList());

        familyIds.addAll(childIds);

        return familyIds;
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

        } catch (Exception e) {
            log.error("❌ [AliCategoryService] 동기화 실패: {}", e.getMessage(), e);
        }
    }
}
