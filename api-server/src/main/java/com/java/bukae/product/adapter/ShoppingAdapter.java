package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;

import java.util.List;

/**
 * <h2>쇼핑몰별 연동 표준 인터페이스</h2>
 * <p>
 * 모든 쇼핑몰 API 연동 클래스는 본 인터페이스를 구현해야 합니다.
 * 각 어댑터는 외부 API의 데이터를 우리 서비스의 표준 규격인 {@link ProductResponse}로 변환할 책임을 가집니다.
 * </p>
 *
 * <h3>🛠 설계 의도</h3>
 * <ul>
 * <li><b>OCP(Open-Closed Principle):</b> 새로운 쇼핑몰 추가 시 기존 코드 수정 없이 확장 가능.</li>
 * <li><b>Strategy Pattern:</b> 실행 시점에 사용자 요청에 맞는 어댑터를 동적으로 선택.</li>
 * </ul>
 */
public interface ShoppingAdapter {

    /**
     * 사용자의 의도(키워드, 가격 등)를 바탕으로 상품을 검색합니다.
     *
     * @param intent Gemini가 분석한 구조화된 검색 의도
     * @return 우리 서비스 표준 상품 리스트
     */
    List<ProductResponse> search(SearchIntent intent);

    /**
     * 해당 쇼핑몰의 실시간 인기 상품(Trending) 리스트를 조회합니다.
     * 주로 메인 화면 노출용으로 사용됩니다.
     *
     * @return 인기 상품 리스트
     */
    List<ProductResponse> fetchTrending();

    /**
     * 해당 어댑터가 지원하는 쇼핑몰 타입을 반환합니다.
     * {@link com.java.bukae.product.service.ShoppingAdapterRegistry}에서 어댑터를 식별할 때 사용됩니다.
     *
     * @return 쇼핑몰 타입 (ALI_EXPRESS, NAVER_SHOPPING 등)
     */
    MallType getMallType();
}