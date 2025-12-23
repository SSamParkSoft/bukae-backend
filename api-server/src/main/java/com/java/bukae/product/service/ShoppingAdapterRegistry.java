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
 * 전략 패턴(Strategy Pattern)을 지원하기 위해 등록된 어댑터들을 관리합니다.
 */
@Component
public class ShoppingAdapterRegistry {

    private final Map<MallType, ShoppingAdapter> adapterMap;

    /**
     * List 타입 주입을 통해 모든 구현체를 자동으로 수집합니다.
     */
    public ShoppingAdapterRegistry(List<ShoppingAdapter> adapters) {
        this.adapterMap = new EnumMap<>(MallType.class);
        adapters.forEach(adapter -> adapterMap.put(adapter.getMallType(), adapter));
    }

    /**
     * 특정 쇼핑몰 어댑터를 조회합니다. 지원하지 않는 경우 예외를 발생시킵니다.
     */
    public ShoppingAdapter getAdapter(MallType mallType) {
        return Optional.ofNullable(adapterMap.get(mallType))
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.INVALID_INPUT_VALUE,
                        mallType + "은(는) 현재 연동 준비 중인 쇼핑몰입니다."
                ));
    }

    /**
     * 전체 검색(ALL)을 위한 전체 어댑터 리스트를 반환합니다.
     */
    public List<ShoppingAdapter> getAllAdapters() {
        return List.copyOf(adapterMap.values());
    }
}