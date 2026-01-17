package com.java.bukae.product.adapter.coupang;

import com.java.bukae.external.coupang.CoupangClient;
import com.java.bukae.product.dto.coupang.CoupangProductResponse;
import com.java.bukae.product.dto.coupang.CoupangSearchRawResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

/**
 * <h2>CoupangAdapter 단위 테스트</h2>
 * <p>
 * 쿠팡 파트너스 어댑터의 비즈니스 로직(키워드 우선순위, 매핑, 장애 격리)을 검증합니다.<br>
 * 외부 연동({@link CoupangClient})은 Mocking 되어 있습니다.
 * </p>
 */
@ExtendWith(MockitoExtension.class)
class CoupangAdapterTest {

        @Mock
        private CoupangClient client;

        @Mock
        private CoupangProductMapper productMapper;

        @InjectMocks
        private CoupangAdapter adapter;

        @Nested
        @DisplayName("Search Logic")
        class SearchLogicTest {

                @ParameterizedTest(name = "Keyword: {0}")
                @ValueSource(strings = {
                                "노트북",
                                "게이밍 노트북",
                                "맥북",
                                "사무용 노트북"
                })
                @DisplayName("search_shouldPrioritizeKoreanKeyword: 한국어 키워드로 정상 검색 및 매핑된다")
                void search_shouldPrioritizeKoreanKeyword(String krKeyword) {
                        // given
                        SearchIntent intent = createIntent(krKeyword);
                        CoupangSearchRawResponse mockResponse = createMockResponse();

                        given(client.search(anyString(), any(), any())).willReturn(mockResponse);
                        given(productMapper.toResponse(any())).willAnswer(invocation -> {
                                CoupangSearchRawResponse.ProductItem item = invocation.getArgument(0);
                                return CoupangProductResponse.builder()
                                                .productId(String.valueOf(item.getProductId()))
                                                .title(item.getProductName())
                                                .mallType(MallType.COUPANG.name())
                                                .build();
                        });

                        // when
                        List<ProductResponse> results = adapter.search(intent, "tracking-id");

                        // then
                        assertThat(results).hasSize(1);

                        ProductResponse product = results.get(0);
                        assertThat(product.title()).isEqualTo("Coupang Item");
                        assertThat(product.getMallType()).isEqualTo(MallType.COUPANG.name());
                        assertThat(product).isInstanceOf(CoupangProductResponse.class);
                }

                @Test
                @DisplayName("search_shouldReturnEmpty_whenNoKeyword: 검색 키워드가 없으면 API 호출 없이 빈 리스트를 반환한다")
                void search_shouldReturnEmpty_whenNoKeyword() {
                        // given
                        SearchIntent intent = new SearchIntent(
                                        List.of(),
                                        null,
                                        null,
                                        null,
                                        null,
                                        null,
                                        null,
                                        10,
                                        null,
                                        null);

                        // when
                        List<ProductResponse> results = adapter.search(intent, null);

                        // then
                        assertThat(results).isEmpty();
                }

                @Test
                @DisplayName("search_shouldReturnEmpty_whenApiFails: 외부 API 예외 발생 시 빈 리스트를 반환하여 장애를 격리한다")
                void search_shouldReturnEmpty_whenApiFails() {
                        // given
                        SearchIntent intent = createIntent("노트북");

                        given(client.search(anyString(), any(), any()))
                                        .willThrow(new RuntimeException("API Error"));

                        // when
                        List<ProductResponse> results = adapter.search(intent, null);

                        // then
                        assertThat(results).isEmpty();
                }
        }

        // =========================
        // Helper Methods
        // =========================

        private SearchIntent createIntent(String krKeyword) {
                return new SearchIntent(
                                List.of(krKeyword),
                                krKeyword,
                                "Laptop",
                                null,
                                "VOLUME_DESC",
                                null,
                                null,
                                20,
                                null,
                                null);
        }

        private CoupangSearchRawResponse createMockResponse() {
                CoupangSearchRawResponse.ProductItem item = new CoupangSearchRawResponse.ProductItem();
                item.setProductId(12345L);
                item.setProductName("Coupang Item");
                item.setProductPrice(10000L);
                item.setProductImage("https://img.coupang.com");
                item.setProductUrl("http://url");

                CoupangSearchRawResponse.CoupangData data = new CoupangSearchRawResponse.CoupangData();
                data.setProductData(List.of(item));

                CoupangSearchRawResponse response = new CoupangSearchRawResponse();
                response.setRCode("0");
                response.setData(data);

                return response;
        }
}
