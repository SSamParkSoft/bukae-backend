package com.java.bukae.product.application;

import com.java.bukae.product.adapter.ShoppingAdapter;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.product.service.ProductSearchFilter;
import com.java.bukae.product.service.SearchIntentService;
import com.java.bukae.product.service.ShoppingAdapterRegistry;
import com.java.bukae.user.entity.mall.UserMallConfig;
import com.java.bukae.user.repository.mall.UserMallConfigRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProductSearchFacadeTest {

        @Mock
        private SearchIntentService intentService;

        @Mock
        private ProductSearchFilter searchFilter;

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

        @Test
        @DisplayName("정상 흐름: 서비스들을 조율하여 검색 결과를 반환한다")
        void search_shouldOrchestrateServices() {
                // given
                UUID userId = UUID.randomUUID();
                ProductSearchRequest request = new ProductSearchRequest("노트북", MallType.ALL, null, null);
                SearchIntent mockIntent = createMockIntent("노트북");

                // Executor Immediate Execution
                doAnswer(invocation -> {
                        Runnable r = invocation.getArgument(0);
                        r.run();
                        return null;
                }).when(apiExecutor).execute(any());

                // 1. Config
                given(userMallConfigRepository.findAllByUserId(userId)).willReturn(Collections.emptyList());

                // 2. Intent Service
                given(intentService.resolveIntents(request)).willReturn(Map.of(MallType.COUPANG, mockIntent));

                // 3. Adapter Registry
                given(adapterRegistry.getAllAdapters()).willReturn(List.of(mockCoupangAdapter));
                given(mockCoupangAdapter.getMallType()).willReturn(MallType.COUPANG);

                // 4. Adapter Execution
                ProductResponse rawProduct = createMockProduct("노트북 (Raw)", 10000L);
                given(mockCoupangAdapter.search(mockIntent, null)).willReturn(List.of(rawProduct));

                // 5. Filter (Validation)
                given(searchFilter.isValidPriceRange(any(), any(), any())).willReturn(true);

                // 6. Filter (Final Aggregation)
                ProductResponse filteredProduct = createMockProduct("노트북 (Filtered)", 10000L);
                given(searchFilter.filterAndLimit(any(), any())).willReturn(List.of(filteredProduct));

                // when
                List<ProductResponse> results = facade.search(request, userId);

                // then
                assertThat(results).hasSize(1);
                assertThat(results.get(0).title()).isEqualTo("노트북 (Filtered)");

                verify(intentService).resolveIntents(request);
                verify(mockCoupangAdapter).search(mockIntent, null);
                verify(searchFilter).isValidPriceRange(eq(rawProduct), any(), any());
                verify(searchFilter).filterAndLimit(any(), eq(mockIntent));
        }

        @Test
        @DisplayName("Tracking ID: 사용자 설정 ID를 우선하여 전달한다")
        void search_shouldPassTrackingId() {
                // given
                UUID userId = UUID.randomUUID();
                String userTrackingId = "my-code";
                ProductSearchRequest request = new ProductSearchRequest("노트북", MallType.COUPANG, userTrackingId, null);
                SearchIntent mockIntent = createMockIntent("노트북");

                doAnswer(invocation -> {
                        Runnable r = invocation.getArgument(0);
                        r.run();
                        return null;
                }).when(apiExecutor).execute(any());

                given(userMallConfigRepository.findAllByUserId(userId)).willReturn(Collections.emptyList());
                given(intentService.resolveIntents(request)).willReturn(Map.of(MallType.COUPANG, mockIntent));
                given(adapterRegistry.getAdapter(MallType.COUPANG)).willReturn(mockCoupangAdapter);
                given(mockCoupangAdapter.getMallType()).willReturn(MallType.COUPANG);
                given(mockCoupangAdapter.search(any(), eq(userTrackingId))).willReturn(List.of());

                // Filter mocks for empty result safety
                // given(searchFilter.filterAndLimit(any(), any())).willReturn(List.of()); //
                // Not needed if stream is empty

                // when
                facade.search(request, userId);

                // then
                verify(mockCoupangAdapter).search(mockIntent, userTrackingId);
        }

        // Helper
        private SearchIntent createMockIntent(String keyword) {
                return new SearchIntent(
                                List.of(keyword), keyword, "English",
                                List.of(), "VOLUME", null, null, 10, null, null);
        }

        private ProductResponse createMockProduct(String title, Long price) {
                return com.java.bukae.product.dto.coupang.CoupangProductResponse.builder()
                                .productId("ID")
                                .title(title)
                                .salePrice(price)
                                .currency("KRW")
                                .mallName("COUPANG")
                                .mallType(MallType.COUPANG.name())
                                .build();
        }
}
