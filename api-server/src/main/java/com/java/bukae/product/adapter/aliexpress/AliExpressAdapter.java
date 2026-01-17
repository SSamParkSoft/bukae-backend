package com.java.bukae.product.adapter.aliexpress;

import com.java.bukae.product.adapter.ShoppingAdapter;
import com.java.bukae.product.dto.aliexpress.AliSearchRawItem;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * <h2>알리익스프레스 어댑터 (AliExpress Adapter)</h2>
 * <p>
 * 도메인 계층의 검색 의도(SearchIntent)를 받아 알리익스프레스 검색 프로세스를 조율(Orchestrate)합니다.
 * </p>
 * 
 * <h3>구조 (Refactored for SRP)</h3>
 * <ul>
 * <li><b>Executor:</b> {@link AliExpressSearchExecutor} - 병렬 API 호출 수행</li>
 * <li><b>Processor:</b> {@link AliExpressResultProcessor} - 중복 제거, AI 필터링,
 * 정렬</li>
 * <li><b>Mapper:</b> {@link AliExpressProductMapper} - DTO 변환</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressAdapter implements ShoppingAdapter {

    private final AliExpressSearchExecutor searchExecutor;
    private final AliExpressResultProcessor resultProcessor;
    private final AliExpressProductMapper productMapper;

    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        // 1. [Guard] 키워드 유효성 검사
        if (CollectionUtils.isEmpty(intent.keywords())) {
            log.warn("⚠️ [AliExpress Adapter] 검색 키워드가 없어 빈 결과를 반환합니다.");
            return Collections.emptyList();
        }

        try {
            // 2. [Execution] 병렬 API 호출
            List<AliSearchRawItem> rawItems = searchExecutor.execute(intent, userTrackingId);

            // 3. [Processing] 필터링, 정렬, 비즈니스 로직 적용
            List<AliSearchRawItem> processedItems = resultProcessor.process(rawItems, intent);

            int infoLogLimit = Math.min(processedItems.size(), 5);
            log.debug("Logic Check - First 5 titles: {}", processedItems.subList(0, infoLogLimit).stream()
                    .map(AliSearchRawItem::getProductTitle).collect(Collectors.joining(", ")));

            // 4. [Mapping] 최종 응답 변환 (Limit 적용)
            int requestedSize = intent.pageSize() != null ? intent.pageSize() : 20;

            return processedItems.stream()
                    .limit(requestedSize)
                    .map(productMapper::toResponse)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("❌ [AliExpress Adapter] 검색 프로세스 장애: {}", e.getMessage(), e);
            return Collections.emptyList();
        }
    }

    @Override
    public MallType getMallType() {
        return MallType.ALI_EXPRESS;
    }
}