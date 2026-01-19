package com.java.bukae.external.aliexpress.service;

import com.java.bukae.external.aliexpress.AliExpressClient;
import com.java.bukae.external.aliexpress.dto.AliCategoryDto;
import com.java.bukae.external.aliexpress.entity.AliCategory;
import com.java.bukae.external.aliexpress.repository.AliCategoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 알리익스프레스 카테고리 데이터 동기화 서비스
 * - 외부 API로부터 카테고리 트리를 가져와 DB에 저장하는 역할을 전담합니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AliCategorySyncService {

    private final AliExpressClient aliExpressClient;
    private final AliCategoryRepository aliCategoryRepository;

    /**
     * 알리익스프레스 API로부터 전체 카테고리 트리를 동기화합니다.
     * 루트 카테고리를 먼저 조회한 후, 각 루트의 하위 카테고리를 재귀적으로 조회하지 않고 1 Depth만 조회합니다.
     */
    public void syncAllCategories() {
        try {
            log.info("🚀 [AliCategorySync] 카테고리 전체 목록 조회 및 동기화를 시작합니다.");

            // 1. 전체 카테고리 한번에 조회
            List<AliCategoryDto> allDtos = aliExpressClient.fetchCategories();

            if (allDtos.isEmpty()) {
                log.warn("⚠️ [AliCategorySync] 동기화 경고: 카테고리 조회 결과가 없습니다.");
                return;
            }

            // 2. Entity 변환
            List<AliCategory> categories = allDtos.stream()
                    .map(dto -> {
                        boolean isSub = (dto.getParentCategoryId() != null && dto.getParentCategoryId() > 0);
                        return new AliCategory(dto.getCategoryId(), dto.getCategoryName(),
                                dto.getParentCategoryId(), isSub);
                    })
                    .collect(Collectors.toList());

            // 3. 일괄 저장 (Upsert 성격으로 동작하길 기대, JPA saveAll은 ID 존재시 update 수행)
            aliCategoryRepository.saveAll(categories);

            log.info("✅ [AliCategorySync] 카테고리 동기화 완료: 총 {}개 저장됨.", categories.size());

        } catch (Exception e) {
            log.error("❌ [AliCategorySync] 동기화 중 오류 발생: {}", e.getMessage(), e);
        }
    }
}
