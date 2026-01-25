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
 * </p>
 */
@Tag(name = "Product - Search", description = "AI 기반 고밀도 상품 통합 검색 (실시간 동기 응답)")
public interface ProductSearchControllerDocs {

  @Operation(summary = "AI 상품 통합 검색 (Hybrid Search)", description = """
      ### 🚀 하이브리드 검색 프로세스 (Text + AI Re-ranking)
      단순 키워드 매칭이 아닌, AI가 사용자의 의도를 분석하여 최적의 상품을 찾아내는 **차세대 검색**입니다.
      <br>
      <ol>
          <li><b>Intent Analysis:</b> 사용자 검색어(Query)의 숨은 의도를 파악합니다. (예: "자취생 로청" -> "가성비, 흡입력, 공간절약")</li>
          <li><b>Vector & Keyword Search:</b> 알리익스프레스/쿠팡 등 제휴 쇼핑몰에서 광범위하게 데이터를 수집합니다.</li>
          <li><b>AI Re-ranking:</b> 수집된 상품을 AI가 다시 분석하여, 실제 구매 확률이 높은 순으로 재정렬합니다.</li>
      </ol>

      ---
      #### 💡 프론트엔드 연동 가이드
      1. **Time-out 설정:** AI 심층 분석으로 인해 응답까지 약 **3~7초**가 소요됩니다. (Timeout 30초 이상 권장)
      2. **UX 제안:** "AI가 상품 리뷰를 분석 중입니다..."와 같은 로딩 애니메이션을 적극 활용해주세요.
      """, security = @SecurityRequirement(name = "bearerAuth"))
  @ApiResponses(value = {
      @ApiResponse(responseCode = "200", description = "✅ 검색 성공 (AI 분석 결과 및 상품 리스트 반환)", content = @Content(mediaType = "application/json", array = @ArraySchema(schema = @Schema(implementation = ProductResponse.class)), examples = @ExampleObject(name = "통합 검색 결과 예시", value = """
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
      @ApiResponse(responseCode = "400", description = "❌ 요청 부적격 (검색어 누락 등)", content = @Content),
      @ApiResponse(responseCode = "401", description = "❌ 인증 실패 (Bearer 토큰 만료 또는 누락)", content = @Content),
      @ApiResponse(responseCode = "500", description = "❌ 서버 에러 (AI 모듈 장애 또는 외부 API 통신 실패)", content = @Content)
  })
  ResponseEntity<List<ProductResponse>> search(
      @RequestBody @Parameter(description = "검색 요청 정보 (query: 검색어, targetMall: ALI_EXPRESS/ALL)", required = true) ProductSearchRequest request,

      @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal userPrincipal);
}