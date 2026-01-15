package com.java.bukae.product.adapter;

import com.java.bukae.external.aliexpress.AliExpressClient;
import com.java.bukae.product.dto.AliExpressProductResponse;
import com.java.bukae.product.dto.AliSearchRawItem;
import com.java.bukae.product.dto.AliSearchRawResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

/**
 * <h2>AliExpressAdapter 단위 테스트</h2>
 * <p>
 * 알리익스프레스 어댑터의 비즈니스 로직(검색어 우선순위, 파싱, 예외 격리)을 검증합니다.<br>
 * 외부 API 클라이언트({@link AliExpressClient})는 Mocking 하여 순수 어댑터 로직만 테스트합니다.
 * </p>
 */
@ExtendWith(MockitoExtension.class)
class AliExpressAdapterTest {

        @Mock
        private AliExpressClient client;

        // @Mock
        // private com.java.bukae.external.aliexpress.service.AliCategoryService
        // aliCategoryService;

        @Mock
        private com.java.bukae.external.gemini.service.GeminiClient geminiClient;

        @InjectMocks
        private AliExpressAdapter adapter;

        @Nested
        @DisplayName("Search Logic")
        class SearchLogicTest {

                @Test
                @DisplayName("search_shouldFilterIrrelevantCategories: 요청 카테고리와 루트가 다른 상품은 필터링되어야 한다")
                void search_shouldFilterIrrelevantCategories() {
                        // given
                        Long targetCategoryId = 2L; // Food
                        Long irrelevantRootId = 15L; // Home & Garden

                        SearchIntent intent = new SearchIntent(
                                        List.of("test"), "test", null,
                                        List.of(new SearchIntent.KeywordPair("test", null)),
                                        "VOLUME_DESC", null, null, 20,
                                        List.of(targetCategoryId), // Target: Food
                                        null);

                        // Mock Response: 1 Valid Item (Food), 1 Invalid Item (Home)
                        AliSearchRawItem validItem = createItem(100L, "Delicious Food", targetCategoryId, 20L); // Root=2
                        AliSearchRawItem invalidItem = createItem(200L, "Garden Tool", irrelevantRootId, 150L); // Root=15

                        AliSearchRawResponse mockResponse = wrapItemsInResponse(List.of(validItem, invalidItem));

                        given(client.fetchFromAliApi(any(), any(), anyInt())).willReturn(mockResponse);

                        // AliCategoryService Mocking Not Needed for simple ID check
                        // given(aliCategoryService.getRootCategoryId(targetCategoryId)).willReturn(targetCategoryId);
                        // given(aliCategoryService.getRootCategoryId(irrelevantRootId)).willReturn(irrelevantRootId);

                        // Gemini Client Mocking (Allow valid items)
                        given(geminiClient.filterRelevantItems(any(), any())).willReturn(List.of(100L));

                        // when
                        List<ProductResponse> results = adapter.search(intent, null);

                        // then
                        // Invalid Item should be removed
                        assertThat(results).hasSize(1);
                        assertThat(results.get(0).title()).isEqualTo("Delicious Food");
                }

                @Test
                @DisplayName("search_shouldReturnEmpty_whenNoKeywords: 검색 키워드가 없으면 API 호출 없이 빈 리스트를 반환한다")
                void search_shouldReturnEmpty_whenNoKeywords() {
                        // given
                        SearchIntent intent = new SearchIntent(Collections.emptyList(), null, null, null, null, null,
                                        null, 20, null, null);

                        // when
                        List<ProductResponse> results = adapter.search(intent, null);

                        // then
                        assertThat(results).isEmpty();
                }

                @Test
                @DisplayName("search_shouldReturnEmpty_whenClientThrowsException: 외부 API 예외 발생 시 빈 리스트를 반환하여 장애를 격리한다")
                void search_shouldReturnEmpty_whenClientThrowsException() {
                        // given
                        SearchIntent intent = createIntent("노트북", "Laptop");

                        given(client.fetchFromAliApi(any(), any(), anyInt()))
                                        .willThrow(new RuntimeException("Network Error"));

                        // when
                        List<ProductResponse> results = adapter.search(intent, null);

                        // then
                        assertThat(results).isEmpty();
                }
        }

        @Nested
        @DisplayName("Parsing Logic")
        class ParsingLogicTest {

                @Test
                @DisplayName("search_shouldParseComplexData: 가격, 평점(%), 판매량(Sales) 문자열을 숫자형으로 정확히 변환한다")
                void search_shouldParseComplexData() {
                        // given
                        AliSearchRawItem item = new AliSearchRawItem();
                        item.setProductId(12345L);
                        item.setProductTitle("Complex Item");
                        item.setProductMainImageUrl("https://img.com");

                        AliSearchRawItem.SmallImageWrapper wrapper = new AliSearchRawItem.SmallImageWrapper();
                        wrapper.setStringList(Collections.emptyList());
                        item.setSmallImageWrapper(wrapper);

                        item.setSalePrice("12345.67"); // Double String -> Long
                        item.setOriginalPrice("invalid"); // Parse Error -> 0L
                        item.setEvaluateRate("80%"); // "80%" -> 4.0
                        item.setLastestVolume("1,000+ sold"); // "1,000+ sold" -> 1000

                        AliSearchRawResponse response = wrapItemsInResponse(List.of(item));

                        given(client.fetchFromAliApi(any(), any(), anyInt())).willReturn(response);
                        given(geminiClient.filterRelevantItems(any(), any())).willReturn(List.of(12345L));

                        // when
                        List<ProductResponse> results = adapter.search(createIntent("test", "test"), null);

                        // then
                        assertThat(results).hasSize(1);
                        assertThat(results.get(0)).isInstanceOf(AliExpressProductResponse.class);

                        AliExpressProductResponse product = (AliExpressProductResponse) results.get(0);

                        assertThat(product.salePrice()).isEqualTo(12345L); // 12345.67 -> 12345
                        assertThat(product.getOriginalPrice()).isZero();
                        assertThat(product.getRating()).isEqualTo(4.0);
                        assertThat(product.getSalesVolume()).isEqualTo(1000);
                }
        }

        // =========================
        // Helper Methods
        // =========================

        private AliSearchRawItem createItem(Long id, String title, Long cat1, Long cat2) {
                AliSearchRawItem item = new AliSearchRawItem();
                item.setProductId(id);
                item.setProductTitle(title);
                item.setFirstLevelCategoryId(cat1);
                item.setSecondLevelCategoryId(cat2);
                item.setProductMainImageUrl("http://img.com");
                return item;
        }

        private SearchIntent createIntent(String krKeyword, String enKeyword) {
                return new SearchIntent(
                                List.of(krKeyword),
                                krKeyword,
                                enKeyword,
                                null,
                                "VOLUME_DESC",
                                null,
                                null,
                                20,
                                null,
                                null);
        }

        private AliSearchRawResponse wrapItemsInResponse(List<AliSearchRawItem> items) {
                AliSearchRawResponse.ProductWrapper productWrapper = new AliSearchRawResponse.ProductWrapper();
                productWrapper.setProductList(items);

                AliSearchRawResponse.ResultData resultData = new AliSearchRawResponse.ResultData();
                resultData.setProducts(productWrapper);

                AliSearchRawResponse.RespResult respResult = new AliSearchRawResponse.RespResult();
                respResult.setRespCode(200);
                respResult.setResult(resultData);

                AliSearchRawResponse.QueryResponse queryResponse = new AliSearchRawResponse.QueryResponse();
                queryResponse.setRespResult(respResult);

                AliSearchRawResponse response = new AliSearchRawResponse();
                response.setQueryResponse(queryResponse);

                return response;
        }
}
