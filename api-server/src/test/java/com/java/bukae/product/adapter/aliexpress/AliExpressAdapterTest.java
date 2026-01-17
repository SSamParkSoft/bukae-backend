package com.java.bukae.product.adapter.aliexpress;

import com.java.bukae.product.dto.aliexpress.AliExpressProductResponse;
import com.java.bukae.product.dto.aliexpress.AliSearchRawItem;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

/**
 * <h2>AliExpressAdapter 단위 테스트 (Refactored)</h2>
 * <p>
 * 리팩토링된 어댑터는 오케스트레이션(조율) 역할만 수행하므로,
 * 하위 컴포넌트(Executor, Processor, Mapper)와의 상호작용 및 예외 처리를 검증합니다.
 * </p>
 */
@ExtendWith(MockitoExtension.class)
class AliExpressAdapterTest {

        @Mock
        private AliExpressSearchExecutor searchExecutor;

        @Mock
        private AliExpressResultProcessor resultProcessor;

        @Mock
        private AliExpressProductMapper productMapper;

        @InjectMocks
        private AliExpressAdapter adapter;

        @Test
        @DisplayName("search: 검색 키워드가 없으면 하위 컴포넌트 호출 없이 빈 리스트 반환")
        void search_shouldReturnEmpty_whenNoKeywords() {
                // given
                SearchIntent intent = new SearchIntent(Collections.emptyList(), null, null, null, null, null, null, 20,
                                null, null);

                // when
                List<ProductResponse> results = adapter.search(intent, null);

                // then
                assertThat(results).isEmpty();
                // Executor should not be called
                verify(searchExecutor, org.mockito.Mockito.never()).execute(any(), any());
        }

        @Test
        @DisplayName("search: 실행 중 예외 발생 시 빈 리스트 반환 (장애 격리)")
        void search_shouldReturnEmpty_whenExceptionOccurs() {
                // given
                SearchIntent intent = createIntent("test");
                given(searchExecutor.execute(any(), any())).willThrow(new RuntimeException("Executor Failed"));

                // when
                List<ProductResponse> results = adapter.search(intent, null);

                // then
                assertThat(results).isEmpty();
        }

        @Test
        @DisplayName("search: 정상 흐름 (Execute -> Process -> Map)")
        void search_shouldOrchestrateComponents() {
                // given
                SearchIntent intent = createIntent("test");
                AliSearchRawItem rawItem = new AliSearchRawItem();
                ProductResponse mappedResponse = AliExpressProductResponse.builder().productId("1").build();

                given(searchExecutor.execute(any(), any())).willReturn(List.of(rawItem));
                given(resultProcessor.process(any(), any())).willReturn(List.of(rawItem));
                given(productMapper.toResponse(any())).willReturn(mappedResponse);

                // when
                List<ProductResponse> results = adapter.search(intent, "trackingId");

                // then
                assertThat(results).hasSize(1);
                assertThat(results.get(0)).isEqualTo(mappedResponse);

                verify(searchExecutor).execute(intent, "trackingId");
                verify(resultProcessor).process(List.of(rawItem), intent);
                verify(productMapper).toResponse(rawItem);
        }

        private SearchIntent createIntent(String keyword) {
                return new SearchIntent(
                                List.of(keyword),
                                keyword,
                                null,
                                null, "VOLUME_DESC", null, null, 20, null, null);
        }
}
