package com.java.bukae.product.controller.docs;

import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.security.principal.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;

/**
 * <h2>상품 검색 도메인 API 명세 (v3.0 - Synchronous)</h2>
 * <p>
 * AI(Gemini) 분석과 쇼핑몰 데이터 수집을 결합한 통합 검색 인터페이스입니다.
 * 2025-12-26 기준: 기존 비동기 방식에서 즉시 응답 방식으로 변경되었습니다.
 * </p>
 */
@Tag(name = "Product Search", description = "AI 기반 고밀도 상품 통합 검색 (실시간 동기 응답)")
public interface ProductSearchControllerDocs {

        @Operation(summary = "AI 상품 통합 검색 (동기)", description = """
                        ### 🚀 검색 프로세스 (Synchronous Architecture)
                        사용자의 검색어를 AI(Gemini)가 심층 분석하여 최적의 쇼핑 키워드를 추출하고,
                        지정된 쇼핑몰(AliExpress 등)의 실시간 데이터를 즉시 반환합니다.

                        ---
                        #### 💡 프론트엔드 개발 가이드
                        1. **단일 요청-응답:** 기존 웹소켓 구독 로직은 더 이상 필요하지 않습니다.
                        2. **로딩 UI 처리:** AI 분석 및 외부 API 통신으로 인해 응답까지 약 **3~7초**가 소요될 수 있습니다.
                           사용자 경험을 위해 "AI가 상품을 분석 중입니다..."와 같은 Skeleton UI 또는 로딩 인디케이터 사용을 권장합니다.
                        3. **타임아웃 주의:** 클라이언트(Axios/Fetch)의 타임아웃 설정을 **최소 60초 이상**으로 유지하십시오.

                        ---
                        #### 💻 연동 예시 (JavaScript/Axios)
                        ```javascript
                        try {
                            const response = await axios.post('/api/v1/products/search', {
                                query: "자취생을 위한 가성비 로봇청소기 추천해줘",
                                targetMall: "ALI_EXPRESS"
                            });
                            const products = response.data; // List<ProductResponse> 수신
                            renderList(products);
                        } catch (error) {
                            console.error("검색 실패:", error.response.data.message);
                        }
                        ```
                        """, security = @SecurityRequirement(name = "Bearer Authentication"))
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "✅ 검색 성공 (AI 분석 결과 및 상품 리스트 반환)", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = ProductResponse.class)), examples = @ExampleObject(name = "상품 리스트 응답 예시 (Polymorphic)", value = """
                                        [
                                          {
                                            "mallType": "ALI_EXPRESS",
                                            "productId": "100500123456789",
                                            "title": "Midea 가성비 로봇청소기 M7 Pro",
                                            "salePrice": 185000,
                                            "originalPrice": 250000,
                                            "currency": "KRW",
                                            "discountRate": "26%",
                                            "thumbnailUrl": "https://ae01.alicdn.com/kf/img.jpg",
                                            "mallName": "AliExpress",
                                            "shopName": "Midea Official Store",
                                            "rating": 4.8,
                                            "salesVolume": 1200,
                                            "commissionRate": "7%"
                                          },
                                          {
                                            "mallType": "COUPANG",
                                            "productId": "7654321",
                                            "title": "Xiaomi 미봇 로봇청소기 S10",
                                            "salePrice": 210000,
                                            "currency": "KRW",
                                            "thumbnailUrl": "https://thumbnail.coupangcdn.com/...",
                                            "mallName": "COUPANG",
                                            "productUrl": "https://link.coupang.com/re/..."
                                          }
                                        ]
                                        """))),
                        @ApiResponse(responseCode = "400", description = "❌ 요청 부적격 (검색어 누락 등)", content = @Content(mediaType = "application/json", examples = @ExampleObject(name = "입력값 오류", value = "{ \"code\": \"C001\", \"message\": \"검색어는 필수 입력 사항입니다.\" }"))),
                        @ApiResponse(responseCode = "401", description = "❌ 인증 실패 (Bearer 토큰 만료 또는 누락)"),
                        @ApiResponse(responseCode = "500", description = "❌ 서버 에러 (AI 모듈 장애 또는 외부 API 통신 실패)")
        })
        ResponseEntity<List<ProductResponse>> search(
                        @RequestBody @Parameter(description = "검색 요청 정보 (query: 검색어, targetMall: ALI_EXPRESS/ALL)", required = true, schema = @Schema(implementation = ProductSearchRequest.class)) ProductSearchRequest request,

                        @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal userPrincipal);
}