package com.java.bukae.product.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.product.adapter.ShoppingAdapter;
import com.java.bukae.product.entity.MallType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class ShoppingAdapterRegistryTest {

    @Mock
    private ShoppingAdapter aliAdapter;
    @Mock
    private ShoppingAdapter coupangAdapter;

    private ShoppingAdapterRegistry registry;

    @BeforeEach
    void setUp() {
        // 생성자 주입 시뮬레이션
        given(aliAdapter.getMallType()).willReturn(MallType.ALI_EXPRESS);
        given(coupangAdapter.getMallType()).willReturn(MallType.COUPANG);

        registry = new ShoppingAdapterRegistry(List.of(aliAdapter, coupangAdapter));
    }

    @Test
    @DisplayName("MallType 으로 올바른 어댑터를 조회한다")
    void getAdapter_shouldReturnCorrectAdapter() {
        // when
        ShoppingAdapter result = registry.getAdapter(MallType.ALI_EXPRESS);

        // then
        assertThat(result).isEqualTo(aliAdapter);
    }

    @Test
    @DisplayName("지원하지 않는 MallType 조회 시 예외가 발생한다")
    void getAdapter_shouldThrowException_whenInvalidType() {
        // given: 레지스트리에 없는 타입이라고 가정 (실제로는 Enum이 제한적이라 null 체크 등, 여기선 단순 로직 검증)
        // 하지만 모든 Enum이 등록되지 않았을 수 있음. 예를 들어 NAVER가 추가되었는데 어댑터는 구현 안 된 경우.
        // 여기선 테스트를 위해 '없는 타입' 시뮬레이션은 어렵지만, 레지스트리에 없는 타입을 요청하면 예외가 터지는지 확인.
        // 현재 로직상 등록되지 않은 키면 에러임.

        // when & then: (만약 MallType.NAVER 같은게 있다면 좋겠지만 현재 Enum에 없으므로, 생성되지 않은 타입을 가정하긴
        // 어려움.
        // 그러나 getAdapter 로직상 map.get() 결과가 null 이면 예외.
        // 가짜로 레지스트리를 비워두고 테스트하면 가능)

        ShoppingAdapterRegistry emptyRegistry = new ShoppingAdapterRegistry(List.of());

        assertThatThrownBy(() -> emptyRegistry.getAdapter(MallType.COUPANG))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("연동 준비 중");
    }

    @Test
    @DisplayName("모든 어댑터 목록을 조회한다")
    void getAllAdapters_shouldReturnAll() {
        // when
        List<ShoppingAdapter> results = registry.getAllAdapters();

        // then
        assertThat(results).hasSize(2);
        assertThat(results).contains(aliAdapter, coupangAdapter);
    }
}
