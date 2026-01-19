package com.java.bukae.product.adapter.coupang;

import com.java.bukae.product.adapter.ShoppingAdapter;
import com.java.bukae.product.dto.coupang.CoupangSearchRawResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.external.coupang.CoupangClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;

/**
 * <h2>쿠팡 어댑터 (Coupang Adapter)</h2>
 * <p>
 * 쿠팡 파트너스 API를 통해 상품 정보를 조회합니다.
 * </p>
 *
 * <h3>주요 특징</h3>
 * <ul>
 * <li><b>HMAC 인증:</b> Client 모듈에 위임하여 복잡한 인증 로직을 처리합니다.</li>
 * <li><b>단일 키워드:</b> 쿠팡 API 특성상 다중 키워드 지원이 제한적이므로 한국어 중심의 최적화된 단일 키워드를
 * 사용합니다.</li>
 * <li><b>장애 격리:</b> 외부 연동 실패 시 안전하게 빈 목록을 반환합니다.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CoupangAdapter implements ShoppingAdapter {

    private final CoupangClient coupangClient;
    private final CoupangProductMapper productMapper;

    /**
     * 쿠팡 상품 검색을 수행합니다.
     *
     * @param intent         검색 의도 (한국어 키워드 우선 사용)
     * @param userTrackingId 쿠팡 파트너스 트래킹 ID (사용자별 수익화 태그)
     * @return 표준화된 상품 목록
     */
    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        // 1. 키워드 검증 (한국어 최적 키워드 우선 사용)
        String searchKeyword = intent.koreanKeyword();

        // [Fix] Strategy가 keywordPairs(신규 규격)로 반환하는 경우 대응
        if (!StringUtils.hasText(searchKeyword) && intent.keywordPairs() != null && !intent.keywordPairs().isEmpty()) {
            searchKeyword = intent.keywordPairs().get(0).kr();
        }

        if (!StringUtils.hasText(searchKeyword)) {
            searchKeyword = (intent.keywords() != null ? String.join(" ", intent.keywords()) : "");
        }

        if (!StringUtils.hasText(searchKeyword)) {
            log.warn("⚠️ [Coupang Adapter] 검색 키워드가 비어 있어 빈 결과를 반환합니다.");
            return Collections.emptyList();
        }

        try {
            // 2. API 호출 (쿠팡 파트너스 API는 limit 최대 10건)
            CoupangSearchRawResponse raw = coupangClient.search(searchKeyword, intent.pageSize(), userTrackingId);

            // 3. 도메인 공통 규격으로 매핑 (Delegation)
            return raw.getProductList().stream()
                    .map(productMapper::toResponse)
                    .toList();

        } catch (Exception e) {
            log.error("❌ [Coupang Adapter] 검색 프로세스 장애 | 의도: {} | 사유: {}", intent, e.getMessage());
            return Collections.emptyList();
        }
    }

    @Override
    public MallType getMallType() {
        return MallType.COUPANG;
    }
}