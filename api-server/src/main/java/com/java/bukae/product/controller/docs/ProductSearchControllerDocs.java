package com.java.bukae.product.controller.docs;

import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.dto.ProductSearchResponse;
import com.java.bukae.security.principal.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * <h2>상품 검색 도메인 API Specification</h2>
 */
@Tag(name = "Product Search", description = "AI 기반 비동기 상품 검색 및 실시간 결과 푸시 API")
@RequestMapping("/api/v1/products")
public interface ProductSearchControllerDocs {

    @Operation(
            summary = "상품 검색 비동기 작업 요청",
            description = """
            ### 🚀 AI 기반 상품 검색 연동 가이드 (Full Flow)
            
            본 API는 **비동기 파이프라인**으로 동작합니다. 호출 후 반드시 웹소켓 구독을 수행해야 결과를 받을 수 있습니다.
            
            ---
            #### 1. 인증 (Authentication)
            - **Header:** `Authorization: Bearer {JWT_TOKEN}` 포함 필수.
            - 권한이 없는 경우 `401 Unauthorized`가 반환됩니다.
            
            #### 2. 작업 요청 (HTTP POST)
            - 사용자의 자연어 쿼리를 전송합니다.
            - 응답으로 받은 `correlationId`를 메모리에 저장하십시오.
            
            #### 3. 웹소켓 설정 (WebSocket/STOMP)
            - **Endpoint:** `/ws-stomp` (SockJS 호환)
            - **Handshake:** 연결 시점에 JWT 토큰 인증이 필요할 수 있습니다.
            
            #### 4. 결과 구독 (Subscription)
            응답받은 `correlationId`를 경로에 포함하여 아래 두 채널을 **즉시** 구독하십시오.
            - **성공 채널:** `/topic/products.{correlationId}`
              - 수신 데이터: `List<ProductResponse>` (상품 정보 리스트)
            - **에러 채널:** `/topic/errors.{correlationId}`
              - 수신 데이터: `String` (장애 발생 메시지)
            
            ---
            *주의: 요청 후 구독이 늦어질 경우 결과 메시지를 놓칠 수 있으므로 즉시 구독을 권장합니다.*
            """,
            security = @SecurityRequirement(name = "Bearer Authentication")
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "202",
                    description = "작업 접수 성공 (Accepted). correlationId를 사용하여 웹소켓 구독을 시작하십시오.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ProductSearchResponse.class),
                            examples = @ExampleObject(
                                    name = "정상 응답 예시",
                                    value = """
                        {
                          "correlationId": "550e8400-e29b-41d4-a716-446655440000",
                          "status": "ACCEPTED"
                        }
                        """
                            )
                    )
            ),
            @ApiResponse(responseCode = "401", description = "인증 실패 (유효하지 않은 토큰)"),
            @ApiResponse(responseCode = "400", description = "요청 파라미터 오류"),
            @ApiResponse(responseCode = "500", description = "서버 내부 장애")
    })
    @PostMapping("/search")
    ResponseEntity<ProductSearchResponse> search(
            @RequestBody
            @Parameter(description = "검색 쿼리 및 조건 명세", required = true)
            ProductSearchRequest request,

            @Parameter(hidden = true)
            @AuthenticationPrincipal UserPrincipal userPrincipal
    );
}