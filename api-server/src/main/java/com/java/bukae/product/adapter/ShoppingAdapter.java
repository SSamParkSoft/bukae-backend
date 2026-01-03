package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;

import java.util.List;

/**
 * <h2>쇼핑몰 검색 어댑터 인터페이스 (Shopping Adapter Interface)</h2>
 *
 * <p>
 * 다양한 외부 쇼핑몰(AliExpress, Coupang 등)의 연동 로직을 추상화하여
 * 도메인 계층(Facade)이 구체적인 구현 내용에 의존하지 않도록 분리합니다.
 * </p>
 *
 * <h3>설계 목적</h3>
 * <ul>
 * <li><b>확장성(Extensibility):</b> 새로운 쇼핑몰 추가 시 기존 비즈니스 로직 수정 없이 구현체만 추가하면 됩니다
 * (OCP 준수).</li>
 * <li><b>캡슐화(Encapsulation):</b> 각 쇼핑몰의 복잡한 API 스펙, 인증 방식, 파라미터 구조를 어댑터 내부로
 * 숨깁니다.</li>
 * <li><b>표준화(Standardization):</b> 상이한 외부 응답 규격을 서비스 표준
 * 모델({@link ProductResponse})로 통일합니다.</li>
 * </ul>
 */
public interface ShoppingAdapter {

    /**
     * 쇼핑몰별 상품 검색을 수행합니다.
     *
     * @param intent
     *                       AI가 분석한 검색 의도 정보 객체
     *                       (키워드, 가격 범위, 정렬 기준, 페이징 정보 등)
     *
     * @param userTrackingId
     *                       사용자별 제휴/트래킹 식별자 (필요 시 사용)
     *                       - 쿠팡 파트너스 API 등에서 수익 배분을 위해 요구됨
     *                       - 해당 기능이 없는 몰의 경우 null이 전달될 수 있음
     *
     * @return
     *         검색된 상품 리스트
     *         - <b>주의:</b> 외부 API 호출 중 예외가 발생하더라도,
     *         상위 로직에 전파하지 않고 <b>빈 리스트</b>를 반환해야 합니다.
     *         (전체 검색 장애 전파 방지)
     */
    List<ProductResponse> search(SearchIntent intent, String userTrackingId);

    /**
     * 본 어댑터가 담당하는 쇼핑몰 타입을 반환합니다.
     * 전략 패턴(Strategy Pattern)에서 어댑터 식별 및 라우팅에 사용됩니다.
     *
     * @return {@link MallType} enum 상수
     */
    MallType getMallType();
}
