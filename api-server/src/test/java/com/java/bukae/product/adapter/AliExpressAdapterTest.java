package com.java.bukae.product.adapter;

import com.java.bukae.external.aliexpress.AliExpressClient;
import com.java.bukae.product.dto.AliSearchRawItem;
import com.java.bukae.product.dto.AliSearchRawResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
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
import static org.mockito.Mockito.mock;

@ExtendWith(MockitoExtension.class)
class AliExpressAdapterTest {

    @Mock
    private AliExpressClient client;

    @InjectMocks
    private AliExpressAdapter adapter;

    @Test
    @DisplayName("영문 키워드가 있으면 우선 사용하고 정상 매핑한다")
    void search_shouldUseEnglishKeyword_andMapResponse() {
        // given
        SearchIntent intent = createIntent("노트북", "Laptop");
        AliSearchRawResponse mockResponse = createMockResponse();

        given(client.fetchFromAliApi(intent, null)).willReturn(mockResponse);

        // when
        List<ProductResponse> results = adapter.search(intent, null);

        // then
        assertThat(results).hasSize(1);
        ProductResponse p = results.get(0);
        assertThat(p.title()).isEqualTo("Ali Item");
        assertThat(p.getMallType()).isEqualTo(MallType.ALI_EXPRESS.name());
    }

    @Test
    @DisplayName("키워드가 없으면 빈 리스트를 반환한다")
    void search_shouldReturnEmpty_whenNoKeywords() {
        // given
        SearchIntent intent = new SearchIntent(Collections.emptyList(), null, null, null, null, null, null, 10);

        // when
        List<ProductResponse> results = adapter.search(intent, null);

        // then
        assertThat(results).isEmpty();
    }

    @Test
    @DisplayName("외부 API 에러 발생 시 빈 리스트를 반환한다 (격리)")
    void search_shouldReturnEmpty_whenApiFails() {
        // given
        SearchIntent intent = createIntent("노트북", "Laptop");
        given(client.fetchFromAliApi(any(), any())).willThrow(new RuntimeException("Network Error"));

        // when
        List<ProductResponse> results = adapter.search(intent, null);

        // then
        assertThat(results).isEmpty();
    }

    @Test
    @DisplayName("데이터 파싱 검증: 가격, 평점(%), 판매량 등 특수 형식을 정상적으로 파싱한다")
    void mapToProductResponse_shouldParseComplexData() {
        // given
        AliSearchRawItem item = new AliSearchRawItem();
        item.setProductId(12345L);
        item.setProductTitle("Complex Item");
        item.setProductMainImageUrl("http://img.com");
        item.setSmallImageWrapper(new AliSearchRawItem.SmallImageWrapper()); // Empty validation check

        // 특수 데이터 설정
        item.setSalePrice("12345.67"); // 소수점 -> Long 변환
        item.setOriginalPrice("invalid"); // 파싱 불가 -> 0
        item.setEvaluateRate("80%"); // 80% -> 4.0
        item.setLastestVolume("1,000+ sold"); // 숫자만 추출 -> 1000

        AliSearchRawResponse response = wrapItemInResponse(item);
        given(client.fetchFromAliApi(any(), any())).willReturn(response);

        // when
        List<ProductResponse> results = adapter.search(createIntent("test", "test"), null);

        // then
        assertThat(results).hasSize(1);

        // ProductResponse(Abstract) -> AliExpressProductResponse(Concrete) Casting
        assertThat(results.get(0)).isInstanceOf(com.java.bukae.product.dto.AliExpressProductResponse.class);
        com.java.bukae.product.dto.AliExpressProductResponse p = (com.java.bukae.product.dto.AliExpressProductResponse) results
                .get(0);

        assertThat(p.salePrice()).isEqualTo(12345L); // Abstract method
        assertThat(p.getOriginalPrice()).isEqualTo(0L); // Lombok Getter
        assertThat(p.getRating()).isEqualTo(4.0); // Lombok Getter
        assertThat(p.getSalesVolume()).isEqualTo(1000); // Lombok Getter
    }

    // --- Helpers ---

    private AliSearchRawResponse wrapItemInResponse(AliSearchRawItem item) {
        AliSearchRawItem.SmallImageWrapper wrapper = new AliSearchRawItem.SmallImageWrapper();
        if (item.getSmallImageWrapper() == null) {
            wrapper.setStringList(Collections.emptyList());
            item.setSmallImageWrapper(wrapper);
        }

        AliSearchRawResponse.ProductWrapper productWrapper = new AliSearchRawResponse.ProductWrapper();
        productWrapper.setProductList(List.of(item));

        AliSearchRawResponse.ResultData resultData = new AliSearchRawResponse.ResultData();
        resultData.setProducts(productWrapper);

        AliSearchRawResponse.RespResult respResult = new AliSearchRawResponse.RespResult();
        respResult.setResult(resultData);
        respResult.setRespCode(200);

        AliSearchRawResponse.QueryResponse queryResponse = new AliSearchRawResponse.QueryResponse();
        queryResponse.setRespResult(respResult);

        AliSearchRawResponse response = new AliSearchRawResponse();
        response.setQueryResponse(queryResponse);
        return response;
    }

    // --- Helpers ---
    private SearchIntent createIntent(String kr, String en) {
        return new SearchIntent(List.of(kr), kr, en, null, "VOLUME", null, null, 10);
    }

    private AliSearchRawResponse createMockResponse() {
        AliSearchRawItem item = new AliSearchRawItem();
        item.setProductId(12345L);
        item.setProductTitle("Ali Item");
        item.setOriginalPrice("1000");
        item.setSalePrice("900");
        item.setProductMainImageUrl("http://img.ali.com/1.jpg");
        // item.setSmallImageUrls is NOT a setter on Item, it uses wrapper.
        // But getSmallImageUrls uses wrapper. So we check Item definition.
        // It has smallImageWrapper.
        AliSearchRawItem.SmallImageWrapper wrapper = new AliSearchRawItem.SmallImageWrapper();
        wrapper.setStringList(Collections.emptyList());
        item.setSmallImageWrapper(wrapper);

        AliSearchRawResponse.ProductWrapper productWrapper = new AliSearchRawResponse.ProductWrapper();
        productWrapper.setProductList(List.of(item));

        AliSearchRawResponse.ResultData resultData = new AliSearchRawResponse.ResultData();
        resultData.setProducts(productWrapper);

        AliSearchRawResponse.RespResult respResult = new AliSearchRawResponse.RespResult();
        respResult.setResult(resultData);
        respResult.setRespCode(200);

        AliSearchRawResponse.QueryResponse queryResponse = new AliSearchRawResponse.QueryResponse();
        queryResponse.setRespResult(respResult);

        AliSearchRawResponse response = new AliSearchRawResponse();
        response.setQueryResponse(queryResponse);

        return response;
    }
}
