package com.java.bukae.product.adapter;

import com.java.bukae.external.coupang.CoupangClient;
import com.java.bukae.product.dto.CoupangSearchRawResponse;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class CoupangAdapterTest {

    @Mock
    private CoupangClient client;

    @InjectMocks
    private CoupangAdapter adapter;

    @Test
    @DisplayName("한국어 키워드로 정상 검색된다")
    void search_shouldUseKoreanKeyword() {
        // given
        SearchIntent intent = createIntent("노트북");
        CoupangSearchRawResponse mockResponse = createMockResponse();

        given(client.search(anyString(), any(), any())).willReturn(mockResponse);

        // when
        List<ProductResponse> results = adapter.search(intent, "tracking-id");

        // then
        assertThat(results).hasSize(1);
        assertThat(results.get(0).title()).isEqualTo("Coupang Item");
        assertThat(results.get(0).getMallType()).isEqualTo(MallType.COUPANG.name());
    }

    @Test
    @DisplayName("검색어가 없으면 빈 결과를 반환한다")
    void search_shouldReturnEmpty_whenNoKeyword() {
        // given
        SearchIntent intent = new SearchIntent(List.of(), null, null, null, null, null, null, 10);

        // when
        List<ProductResponse> results = adapter.search(intent, null);

        // then
        assertThat(results).isEmpty();
    }

    @Test
    @DisplayName("API 오류 시 안전하게 빈 리스트를 반환한다")
    void search_shouldReturnEmpty_whenApiFails() {
        // given
        SearchIntent intent = createIntent("노트북");
        given(client.search(anyString(), any(), any())).willThrow(new RuntimeException("API Error"));

        // when
        List<ProductResponse> results = adapter.search(intent, null);

        // then
        assertThat(results).isEmpty();
    }

    // --- Helpers ---
    private SearchIntent createIntent(String kr) {
        return new SearchIntent(List.of(kr), kr, "Laptop", null, "VOLUME", null, null, 10);
    }

    private CoupangSearchRawResponse createMockResponse() {
        CoupangSearchRawResponse.ProductItem item = new CoupangSearchRawResponse.ProductItem();
        item.setProductId(12345L);
        item.setProductName("Coupang Item");
        item.setProductPrice(10000L);
        item.setProductImage("http://img.coupang.com");
        item.setProductUrl("http://url");

        CoupangSearchRawResponse.CoupangData data = new CoupangSearchRawResponse.CoupangData();
        data.setProductData(List.of(item));

        CoupangSearchRawResponse response = new CoupangSearchRawResponse();
        response.setData(data);
        response.setRCode("0");
        return response;
    }
}
