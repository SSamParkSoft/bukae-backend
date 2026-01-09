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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProductSearchFacadeTest {

        @Mock
        private GeminiClient geminiClient;

        @Mock
        private ShoppingAdapterRegistry adapterRegistry;

        @Mock
        private UserMallConfigRepository userMallConfigRepository;

        @Mock
        private Executor apiExecutor;

        @InjectMocks
        private ProductSearchFacade facade;

        @Mock
        private ShoppingAdapter mockCoupangAdapter;

        // =========================================================
        // 정상 흐름 + 다양한 키워드 케이스 (경고 제거 핵심)
        // =========================================================
        // =========================================================
        // 정상 흐름 + 다양한 키워드 케이스 (경고 제거 핵심)
        // =========================================================
        @ParameterizedTest
        @CsvSource({
                        "노트북, Laptop",
                        "아이폰, iPhone",
                        "청소기, Vacuum",
                        "에어팟, AirPods"
        })
        @DisplayName("정상 흐름: 다양한 검색어에 대해 결과를 병합한다")
        void search_shouldReturnMergedResults_withVariousKeywords(String kr, String en) {
                // given
                UUID userId = UUID.randomUUID();
                ProductSearchRequest request = new ProductSearchRequest(kr, MallType.ALL, null, null);

                // Executor 즉시 실행
                doAnswer(invocation -> {
                        Runnable r = invocation.getArgument(0);
                        r.run();
                        return null;
                }).when(apiExecutor).execute(any());

                given(userMallConfigRepository.findAllByUserId(userId))
                                .willReturn(Collections.emptyList());

                // [Mock] Parallel Strategies
                given(geminiClient.analyzeCoupangStrategy(kr))
                                .willReturn(createMockIntent(kr, en));
                given(geminiClient.analyzeAliStrategy(kr))
                                .willReturn(createMockIntent(kr, en));

                given(adapterRegistry.getAllAdapters())
                                .willReturn(List.of(mockCoupangAdapter));
                given(mockCoupangAdapter.getMallType())
                                .willReturn(MallType.COUPANG);
                given(mockCoupangAdapter.search(any(SearchIntent.class), any()))
                                .willReturn(List.of(createMockProduct(kr + " 상품", 100_000L)));

                // when
                List<ProductResponse> results = facade.search(request, userId);

                // then
                assertThat(results).hasSize(1);
                assertThat(results.get(0).title()).contains(kr);

                verify(mockCoupangAdapter, times(1))
                                .search(any(SearchIntent.class), any());
        }

        // =========================================================
        // Fallback 테스트
        // =========================================================
        @Test
        @DisplayName("Fallback: AI 실패 시 기본 키워드로 검색한다")
        void search_shouldUseFallback_whenAiFails() {
                UUID userId = UUID.randomUUID();
                ProductSearchRequest request = new ProductSearchRequest("망치", MallType.ALL, null, null);

                doAnswer(invocation -> {
                        Runnable r = invocation.getArgument(0);
                        r.run();
                        return null;
                }).when(apiExecutor).execute(any());

                given(userMallConfigRepository.findAllByUserId(userId))
                                .willReturn(Collections.emptyList());

                // [Mock] Throw Exception
                given(geminiClient.analyzeCoupangStrategy(anyString()))
                                .willThrow(new RuntimeException("AI Error"));
                given(geminiClient.analyzeAliStrategy(anyString()))
                                .willThrow(new RuntimeException("AI Error"));

                given(adapterRegistry.getAllAdapters())
                                .willReturn(List.of(mockCoupangAdapter));
                given(mockCoupangAdapter.getMallType())
                                .willReturn(MallType.COUPANG);
                given(mockCoupangAdapter.search(any(SearchIntent.class), any()))
                                .willReturn(Collections.emptyList());

                List<ProductResponse> results = facade.search(request, userId);

                assertThat(results).isEmpty();
                verify(mockCoupangAdapter, times(1))
                                .search(any(SearchIntent.class), any());
        }

        // =========================================================
        // 가격 필터링
        // =========================================================
        @Test
        @DisplayName("가격 범위를 벗어난 상품은 필터링된다")
        void search_shouldFilterResultsByPrice() {
                UUID userId = UUID.randomUUID();
                ProductSearchRequest request = new ProductSearchRequest("의자", MallType.ALL, null, null);

                doAnswer(invocation -> {
                        Runnable r = invocation.getArgument(0);
                        r.run();
                        return null;
                }).when(apiExecutor).execute(any());

                SearchIntent intent = new SearchIntent(
                                List.of("의자"),
                                "의자",
                                "Chair",
                                List.of(new SearchIntent.KeywordPair("의자", "Chair")),
                                "VOLUME",
                                10_000,
                                50_000,
                                10,
                                null);

                given(userMallConfigRepository.findAllByUserId(userId))
                                .willReturn(Collections.emptyList());

                // [Mock]
                given(geminiClient.analyzeCoupangStrategy("의자")).willReturn(intent);
                given(geminiClient.analyzeAliStrategy("의자")).willReturn(intent);

                given(adapterRegistry.getAllAdapters())
                                .willReturn(List.of(mockCoupangAdapter));
                given(mockCoupangAdapter.getMallType())
                                .willReturn(MallType.COUPANG);

                given(mockCoupangAdapter.search(any(SearchIntent.class), any()))
                                .willReturn(List.of(
                                                createMockProduct("싼 의자", 5_000L),
                                                createMockProduct("적당한 의자", 30_000L),
                                                createMockProduct("비싼 의자", 100_000L)));

                List<ProductResponse> results = facade.search(request, userId);

                assertThat(results).hasSize(1);
                assertThat(results.get(0).title()).isEqualTo("적당한 의자");
        }

        // =========================================================
        // Tracking ID 전달
        // =========================================================
        @Test
        @DisplayName("사용자 설정 Tracking ID가 Adapter로 전달된다")
        void search_shouldUseUserTrackingId() {
                UUID userId = UUID.randomUUID();
                String trackingId = "user-tracking-id";

                ProductSearchRequest request = new ProductSearchRequest("노트북", MallType.ALL, null, null);

                doAnswer(invocation -> {
                        Runnable r = invocation.getArgument(0);
                        r.run();
                        return null;
                }).when(apiExecutor).execute(any());

                UserMallConfig config = UserMallConfig.builder()
                                .mallType(MallType.COUPANG)
                                .trackingId(trackingId)
                                .build();

                given(userMallConfigRepository.findAllByUserId(userId))
                                .willReturn(List.of(config));

                // [Mock]
                given(geminiClient.analyzeCoupangStrategy(anyString()))
                                .willReturn(createMockIntent("노트북", "Laptop"));
                given(geminiClient.analyzeAliStrategy(anyString()))
                                .willReturn(createMockIntent("노트북", "Laptop"));

                given(adapterRegistry.getAllAdapters())
                                .willReturn(List.of(mockCoupangAdapter));
                given(mockCoupangAdapter.getMallType())
                                .willReturn(MallType.COUPANG);
                given(mockCoupangAdapter.search(any(SearchIntent.class), any()))
                                .willReturn(List.of(createMockProduct("노트북", 100L)));

                facade.search(request, userId);

                verify(mockCoupangAdapter)
                                .search(any(SearchIntent.class), eq(trackingId));
        }

        // =========================================================
        // Helper
        // =========================================================
        private SearchIntent createMockIntent(String kr, String en) {
                return new SearchIntent(
                                List.of(kr),
                                kr,
                                en,
                                List.of(new SearchIntent.KeywordPair(kr, en)),
                                "VOLUME",
                                null,
                                null,
                                10,
                                null);
        }

        private ProductResponse createMockProduct(String title, Long price) {
                return com.java.bukae.product.dto.CoupangProductResponse.builder()
                                .productId("TEST-" + price)
                                .title(title)
                                .salePrice(price)
                                .currency("KRW")
                                .thumbnailUrl("https://test.com/img.jpg")
                                .mallName("COUPANG")
                                .mallType(MallType.COUPANG.name())
                                .productUrl("https://test.com/item")
                                .build();
        }
}
