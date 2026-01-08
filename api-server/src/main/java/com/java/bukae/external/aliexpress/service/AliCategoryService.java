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

    @PostConstruct
    public void init() {
        // [개발/운영] 서버 시작 시 알리익스프레스 카테고리 최신화 (동기화) 수행
        log.info("🚀 [AliCategoryService] 초기화 시작: 알리익스프레스 루트(Root) 카테고리 정보 동기화를 진행합니다.");
        syncRootCategories();
    }

    @Transactional
    public void syncRootCategories() {
        try {
            // 알리익스프레스 API 규격상 Parent ID가 0이면 최상위 카테고리를 반환합니다.
            List<AliCategoryDto> categoryDtos = aliExpressClient.fetchCategories(0L);

            if (categoryDtos.isEmpty()) {
                log.warn("⚠️ [AliCategoryService] 동기화 경고: 루트 카테고리 조회 결과가 존재하지 않습니다. (API 응답 확인 필요)");
                return;
            }

            List<AliCategory> categories = categoryDtos.stream()
                    .map(dto -> new AliCategory(
                            dto.getCategory_id(),
                            dto.getCategory_name(),
                            dto.getParent_category_id(),
                            false // 루트 카테고리는 하위 분류가 존재하므로 Leaf 노드가 아님을 가정
                    ))
                    .collect(Collectors.toList());

            aliCategoryRepository.saveAll(categories);
            log.info("✅ [AliCategoryService] 동기화 완료: 총 {}개의 루트 카테고리가 갱신되었습니다.", categories.size());
            // 상세 디버깅을 위한 카테고리 목록 로깅 (운영 레벨에 따라 조정 가능)
            categories.forEach(c -> log.info("   - [ID: {}] {}", c.getCategoryId(), c.getCategoryName()));

        } catch (Exception e) {
            log.error("❌ [AliCategoryService] 동기화 실패: 알리익스프레스 카테고리 정보를 가져오는 중 치명적인 오류가 발생했습니다. (사유: {})",
                    e.getMessage(), e);
        }
    }
}
