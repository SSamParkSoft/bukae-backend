package com.java.bukae.product.controller.docs;

import com.java.bukae.product.dto.ProductDetailRequest;
import com.java.bukae.product.dto.ProductSearchResponse;
import com.java.bukae.security.principal.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import jakarta.validation.Valid;

@Tag(name = "02. Product Detail", description = "상품 상세 정보 및 비디오 소스 수집 관리")
public interface ProductDetailControllerDocs {

    @Operation(
            summary = "상품 상세 정보 수집 시작 (비동기)",
            description = """
                    ### [비동기 파이프라인 가이드]
                    본 API는 호출 즉시 작업 식별자인 `correlationId`를 반환하는 **Fire-and-Forget** 방식입니다.
                    
                    **1. HTTP POST 호출:** `/api/v1/products/detail` 엔드포인트로 요청을 보냅니다.
                    **2. WebSocket(STOMP) 구독:** 반환받은 `correlationId`를 사용하여 다음 채널을 구독하십시오.
                       - **성공 데이터 푸시:** `/topic/detail.{correlationId}` (Payload: `ProductDetailResponse`)
                       - **실패 알림 푸시:** `/topic/errors.{correlationId}` (Payload: `String` 에러 메시지)
                    
                    **3. 데이터 활용:**
                       - 수집된 `smallImageUrls` 리스트는 숏폼 영상 제작 워커의 슬라이드 소스로 사용됩니다.
                       - 알리익스프레스 서버 지연에 따라 수집 완료까지 최대 3~5초가 소요될 수 있습니다.""",
            responses = {
                    @ApiResponse(
                            responseCode = "202",
                            description = "작업 수락됨 (Accepted). 응답 본문의 correlationId를 확인하세요.",
                            content = @Content(schema = @Schema(implementation = ProductSearchResponse.class))
                    ),
                    @ApiResponse(responseCode = "400", description = "필수 파라미터(productId 등) 누락"),
                    @ApiResponse(responseCode = "401", description = "인증되지 않은 사용자"),
                    @ApiResponse(responseCode = "500", description = "메시지 큐 서버 통신 장애")
            }
    )
    @PostMapping // 인터페이스에 엔드포인트 계약 명시
    ResponseEntity<ProductSearchResponse> getDetail(
            @Valid @RequestBody ProductDetailRequest request,
            @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal userPrincipal
    );
}