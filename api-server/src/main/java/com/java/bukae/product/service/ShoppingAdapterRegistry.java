package com.java.bukae.product.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.product.adapter.ShoppingAdapter;
import com.java.bukae.product.entity.MallType;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * <h2>쇼핑몰 어댑터 레지스트리</h2>
 *
 * <p>
 * Strategy Pattern을 기반으로
 * 쇼핑몰별 검색 어댑터를 중앙에서 관리하는 레지스트리입니다.
 * </p>
 *
 * <h3>주요 역할</h3>
 * <ul>
 *   <li>등록된 ShoppingAdapter 자동 수집</li>
 *   <li>MallType → Adapter 매핑</li>
 *   <li>지원하지 않는 쇼핑몰 요청에 대한 정책적 예외 처리</li>
 * </ul>
 *
 * <p>
 * 새로운 쇼핑몰이 추가되더라도
 * 이 클래스는 수정되지 않도록 설계되었습니다 (OCP).
 * </p>
 */
@Component
public class ShoppingAdapterRegistry {

    /**
     * MallType 기반 어댑터 맵
     * <p>
     * EnumMap 사용 이유:
     * - enum key 전용 최적화
     * - 빠른 조회 성능
     * - 메모리 효율성
     */
    private final Map<MallType, ShoppingAdapter> adapterMap;

    /**
     * <h2>모든 ShoppingAdapter 자동 등록</h2>
     *
     * <p>
     * Spring이 관리하는 ShoppingAdapter 구현체를
     * List 형태로 주입받아 MallType 기준으로 매핑합니다.
     * </p>
     *
     * <p>
     * 새로운 쇼핑몰 Adapter 추가 시:
     * - @Component 등록
     * - getMallType() 구현
     * 👉 이 레지스트리는 수정 불필요
     * </p>
     */
    public ShoppingAdapterRegistry(List<ShoppingAdapter> adapters) {
        this.adapterMap = new EnumMap<>(MallType.class);

        for (ShoppingAdapter adapter : adapters) {
            MallType mallType = adapter.getMallType();

            /*
             * ⚠️ 운영 안정성 포인트
             * 동일 MallType Adapter가 중복 등록되는 경우
             * 예기치 않은 덮어쓰기를 방지하기 위해 로그 출력
             */
            if (adapterMap.containsKey(mallType)) {
                throw new IllegalStateException(
                        "중복된 ShoppingAdapter 등록 감지: " + mallType
                );
            }

            adapterMap.put(mallType, adapter);
        }
    }

    /**
     * <h2>특정 쇼핑몰 Adapter 조회</h2>
     *
     * @param mallType 요청된 쇼핑몰 타입
     * @return 해당 쇼핑몰 검색 Adapter
     *
     * @throws BusinessException
     *         지원하지 않는 쇼핑몰 요청 시
     *         (정책적 오류 → INVALID_INPUT_VALUE)
     */
    public ShoppingAdapter getAdapter(MallType mallType) {
        return Optional.ofNullable(adapterMap.get(mallType))
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.INVALID_INPUT_VALUE,
                        mallType + "은(는) 현재 연동 준비 중인 쇼핑몰입니다."
                ));
    }

    /**
     * <h2>전체 쇼핑몰 Adapter 조회</h2>
     *
     * <p>
     * MallType.ALL 검색 시 사용됩니다.
     * </p>
     *
     * <p>
     * 실제 병렬 실행, 결과 병합, 실패 허용 전략은
     * Application(Service) 계층에서 담당합니다.
     * </p>
     */
    public List<ShoppingAdapter> getAllAdapters() {
        return List.copyOf(adapterMap.values());
    }
}
