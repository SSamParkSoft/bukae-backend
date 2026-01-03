package com.java.bukae.product.application;

import com.java.bukae.external.gemini.service.GeminiClient;
import com.java.bukae.product.adapter.ShoppingAdapter;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.product.service.ShoppingAdapterRegistry;
import com.java.bukae.user.entity.UserMallConfig;
import com.java.bukae.user.repository.UserMallConfigRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * <h2>ProductSearchFacade 단위 테스트 (Unit Test)</h2>
 * <p>
 * 외부 API나 DB 연결 없이, 순수하게 Java 비즈니스 로직만 검증합니다.
 * Mockito를 사용하여 0.1초 이내에 실행됩니다.
 * </p>
 */
@ExtendWith(MockitoExtension.class) // Spring Context 없이 Mockito만 사용
class ProductSearchFacadeTest {

    @Mock
    private GeminiClient geminiClient;
    @Mock
    private ShoppingAdapterRegistry adapterRegistry;
    @Mock
    private UserMallConfigRepository userMallConfigRepository;
    @Spy
    private Executor apiExecutor = new Executor() {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    };

    @InjectMocks
    private ProductSearchFacade facade;

    @Mock
    private ShoppingAdapter mockCoupangAdapter;

    @Test
    @DisplayName("정상 흐름: AI가 의도를 분석하고 어댑터가 상품을 찾아온다")
    void search_shouldReturnMergedResults_whenEverythingIsNormal() {
        // given
        UUID userId = UUID.randomUUID();
        String query = "노트북";
        ProductSearchRequest request = new ProductSearchRequest(query, MallType.ALL, null, null);

        // 1. Mocking
        given(userMallConfigRepository.findAllByUserId(userId)).willReturn(Collections.emptyList());
        given(geminiClient.analyzeShoppingQuery(query)).willReturn(createMockIntent("노트북", "Laptop"));
        given(adapterRegistry.getAllAdapters()).willReturn(List.of(mockCoupangAdapter));
        given(mockCoupangAdapter.getMallType()).willReturn(MallType.COUPANG);
        given(mockCoupangAdapter.search(any(), any())).willReturn(List.of(createMockProduct("맥북 프로", 2000000L)));

        // when
        List<ProductResponse> results = facade.search(request, userId);

        // then
        assertThat(results).hasSize(1);
        assertThat(results.get(0).title()).isEqualTo("맥북 프로");

        verify(geminiClient).analyzeShoppingQuery(query);
        verify(mockCoupangAdapter).search(any(), any());
    }

    @Test
    @DisplayName("Fallback: AI가 실패해도 검색은 진행되어야 한다")
    void search_shouldUseFallback_whenAiFails() {
        // given
        UUID userId = UUID.randomUUID();
        String query = "망치";
        ProductSearchRequest request = new ProductSearchRequest(query, MallType.ALL, null, null);

        // 1. Mocking: AI 예외 발생
        given(geminiClient.analyzeShoppingQuery(anyString())).willThrow(new RuntimeException("Quota Exceeded"));

        // 2. Mocking: 어댑터 정상 동작
        given(adapterRegistry.getAllAdapters()).willReturn(List.of(mockCoupangAdapter));
        given(mockCoupangAdapter.getMallType()).willReturn(MallType.COUPANG);
        given(mockCoupangAdapter.search(any(), any())).willReturn(Collections.emptyList());

        // when
        List<ProductResponse> results = facade.search(request, userId);

        // then
        assertThat(results).isEmpty();
        verify(mockCoupangAdapter).search(any(), any()); // Fallback 키워드로 호출됨 확인
    }

    @Test
    @DisplayName("가격 필터링: AI가 설정한 Min/Max 가격 범위를 벗어난 상품은 제외된다")
    void search_shouldFilterResultsByPrice() {
        // given
        UUID userId = UUID.randomUUID();
        ProductSearchRequest request = new ProductSearchRequest("의자", MallType.ALL, null, null);

        // Mocking: AI가 Min=10000, Max=50000 설정

        SearchIntent priceIntent = new SearchIntent(
                List.of("의자"), "의자", "Chair", List.of(new SearchIntent.KeywordPair("의자", "Chair")),
                "VOLUME", 10000, 50000, 10);
        given(geminiClient.analyzeShoppingQuery("의자")).willReturn(priceIntent);

        // Mocking: Adapter
        given(userMallConfigRepository.findAllByUserId(userId)).willReturn(Collections.emptyList());
        given(adapterRegistry.getAllAdapters()).willReturn(List.of(mockCoupangAdapter));
        given(mockCoupangAdapter.getMallType()).willReturn(MallType.COUPANG);

        // 상품 3개 리턴 (저가, 정상, 고가)
        ProductResponse cheap = createMockProduct("싼 의자", 5000L);
        ProductResponse normal = createMockProduct("적당한 의자", 30000L);
        ProductResponse expensive = createMockProduct("비싼 의자", 100000L); // Max(50000) * 1.2 = 60000 보다 큼

        given(mockCoupangAdapter.search(any(), any())).willReturn(List.of(cheap, normal, expensive));

        // when
        List<ProductResponse> results = facade.search(request, userId);

        // then
        assertThat(results).hasSize(1);
        assertThat(results.get(0).title()).isEqualTo("적당한 의자");
    }

    @Test
    @DisplayName("사용자 설정: DB에 저장된 Tracking ID가 있으면 Adapter에 전달된다")
    void search_shouldUseUserTrackingId() {
        // given
        UUID userId = UUID.randomUUID();
        ProductSearchRequest request = new ProductSearchRequest("노트북", MallType.ALL, null, null);
        String savedTrackingId = "user-saved-id";

        // Mocking: DB에 저장된 설정
        UserMallConfig config = UserMallConfig.builder()
                .mallType(MallType.COUPANG)
                .trackingId(savedTrackingId)
                .build();
        given(userMallConfigRepository.findAllByUserId(userId)).willReturn(List.of(config));

        // Mocking
        given(geminiClient.analyzeShoppingQuery(anyString())).willReturn(createMockIntent("노트북", "Laptop"));
        given(adapterRegistry.getAllAdapters()).willReturn(List.of(mockCoupangAdapter));
        given(mockCoupangAdapter.getMallType()).willReturn(MallType.COUPANG);
        given(mockCoupangAdapter.search(any(), any())).willReturn(List.of(createMockProduct("노트북", 100L)));

        // when
        facade.search(request, userId);

        // then: adapter.search 호출 시 trackingId가 잘 넘어갔는지 확인
        verify(mockCoupangAdapter).search(any(), org.mockito.ArgumentMatchers.eq(savedTrackingId));
    }

    // --- Helper Methods ---

    private SearchIntent createMockIntent(String kr, String en) {
        return new SearchIntent(
                List.of(kr), kr, en,
                List.of(new SearchIntent.KeywordPair(kr, en)),
                "VOLUME", null, null, 10);
    }

    private ProductResponse createMockProduct(String title, Long price) {
        return com.java.bukae.product.dto.CoupangProductResponse.builder()
                .productId("TEST-ID-" + price) // ID 중복 방지
                .title(title)
                .salePrice(price)
                .currency("KRW")
                .thumbnailUrl("http://test.com/img.jpg")
                .mallName("COUPANG")
                .mallType(MallType.COUPANG.name())
                .productUrl("http://test.com/item")
                .build();
    }
}
