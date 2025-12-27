package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;

import java.util.List;

/**
 * <h2>쇼핑몰 검색 어댑터 인터페이스</h2>
 *
 * <p>
 * 각 쇼핑몰(AliExpress, Amazon, Coupang 등)의
 * 검색 로직을 추상화하기 위한 공통 인터페이스입니다.
 * </p>
 *
 * <p>
 * Application 계층은 이 인터페이스만 의존하며,
 * 실제 외부 API 통신 방식, 파라미터 구조, 응답 파싱은
 * Adapter 구현체에서만 관리합니다.
 * </p>
 *
 * <h3>설계 원칙</h3>
 * <ul>
 *   <li>쇼핑몰 추가 시 기존 코드 수정 최소화 (OCP)</li>
 *   <li>외부 API 장애가 전체 검색 장애로 확산되지 않도록 격리</li>
 * </ul>
 */
public interface ShoppingAdapter {

    /**
     * 쇼핑몰별 상품 검색 수행
     *
     * @param intent
     *        AI가 분석한 검색 의도 정보
     *        (키워드, 가격 상한, 페이지 크기 등)
     *
     * @param userTrackingId
     *        사용자별 제휴/트래킹 식별자
     *        - 일부 쇼핑몰만 사용
     *        - 필요 없는 몰은 null 허용
     *
     * @return
     *        검색된 상품 리스트
     *        - 외부 API 장애 발생 시 예외를 던지지 않고
     *          빈 리스트 반환을 권장
     */
    List<ProductResponse> search(SearchIntent intent, String userTrackingId);

    /**
     * 본 Adapter가 담당하는 쇼핑몰 타입
     *
     * @return MallType enum
     */
    MallType getMallType();
}
