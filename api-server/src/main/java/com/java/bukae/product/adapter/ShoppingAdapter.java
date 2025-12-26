package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.ProductDetailResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import java.util.List;

public interface ShoppingAdapter {
    /**
     * @param intent AI가 분석한 검색 의도 (키워드, 가격 등)
     * @param userTrackingId 사용자별 제휴 식별자 (필요 없는 몰은 null 가능)
     */
    List<ProductResponse> search(SearchIntent intent, String userTrackingId);

    // ⭐️ 상세 조회 기능 표준화
    ProductDetailResponse fetchDetail(String productId, String userTrackingId);

    List<ProductResponse> fetchTrending();
    MallType getMallType();
}