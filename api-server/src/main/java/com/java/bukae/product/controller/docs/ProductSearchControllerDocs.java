package com.java.bukae.product.controller.docs;

import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.dto.ProductSearchResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * <h2>상품 검색 도메인 API 명세 (Asynchronous Interface)</h2>
 * <p>
 * AI 기반의 자연어 분석을 거쳐 알리익스프레스 등 외부 쇼핑몰의 상품을 실시간 검색하는 기능을 제공합니다.
 * </p>
 *
 * <h3>⚠️ 비동기 처리 아키텍처 가이드</h3>
 * <p>
 * 본 API 는 즉각적인 결과를 반환하지 않는 <b>비동기 파이프라인</b>으로 구성되어 있습니다.
 * </p>
 * <ol>
 * <li><b>STEP 1 (HTTP POST):</b> 사용자는 검색 조건과 함께 API 를 호출합니다. 시스템은 즉시 작업 고유 ID(correlationId)를 반환합니다.</li>
 * <li><b>STEP 2 (STOMP Subscribe):</b> 클라이언트는 반환받은 ID 를 이용해 전용 WebSocket 채널을 구독합니다.</li>
 * <li><b>STEP 3 (WebSocket Push):</b> 백엔드에서 AI 분석 및 쇼핑몰 조회가 완료되면 구독 중인 채널로 최종 데이터를 푸시합니다.</li>
 * </ol>
 */
@Tag(name = "Product Search", description = "AI 기반 상품 검색 및 비동기 결과 푸시 관리")
public interface ProductSearchControllerDocs {

    /**
     * <h3>[비동기] 상품 검색 작업 요청</h3>
     * <p>
     * AI 분석을 통해 사용자의 구매 의도를 파악하고, 최적의 제휴 상품 링크를 생성하여 비동기로 배달합니다.
     * </p>
     *
     * <h4>🚀 WebSocket(STOMP) 연동 상세</h4>
     * <ul>
     * <li><b>Connection Endpoint:</b> <code>/ws-stomp</code></li>
     * <li><b>Data Subscribe (성공):</b> <code>/topic/products.{correlationId}</code>
     * <br/> - 수신 데이터: <code>List&lt;ProductResponse&gt;</code> (JSON Array)
     * </li>
     * <li><b>Error Subscribe (실패):</b> <code>/topic/errors.{correlationId}</code>
     * <br/> - 수신 데이터: <code>String</code> (에러 메시지 문구)
     * </li>
     * </ul>
     *
     * @param request 검색 쿼리(자연어), 대상 쇼핑몰 코드, 사용자 개인 트래킹 ID(Affiliate ID)
     * @return 202 Accepted - 작업이 정상 접수되었으며, 추적용 ID(correlationId)가 포함된 응답
     */
    @Operation(
            summary = "상품 검색 파이프라인 가동 (비동기)",
            description = "자연어 기반 AI 분석 및 쇼핑몰 검색 작업을 큐에 등록합니다. 결과는 WebSocket 채널로 개별 전송됩니다."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "202",
                    description = "작업 접수 성공 (Accepted)",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ProductSearchResponse.class),
                            examples = @ExampleObject(
                                    value = "{ \"correlationId\": \"550e8400-e29b-41d4-a716-446655440000\", \"status\": \"ACCEPTED\" }"
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "유효하지 않은 요청 데이터 (필수 파라미터 누락 등)",
                    content = @Content(mediaType = "application/json")
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "사용자 인증 실패 또는 트래킹 권한 없음",
                    content = @Content(mediaType = "application/json")
            ),
            @ApiResponse(
                    responseCode = "500",
                    description = "내부 시스템 장애 (AI 분석 불능 또는 MQ 통신 실패)",
                    content = @Content(mediaType = "application/json")
            )
    })
    ResponseEntity<ProductSearchResponse> search(
            @RequestBody ProductSearchRequest request
    );
}