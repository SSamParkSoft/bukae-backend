package com.java.bukae.product.controller.docs;

import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.dto.ProductSearchResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * <h2>상품 검색 도메인 비동기 API 명세</h2>
 * <p>
 * 본 서비스는 LLM(Gemini)을 활용하여 사용자의 검색 의도를 분석하고,
 * 알리익스프레스 등의 글로벌 커머스에서 실시간으로 상품을 큐레이션합니다.
 * </p>
 * * <h3>🔄 비동기 검색 워크플로우 (Flow)</h3>
 * <ol>
 * <li><b>Client:</b> <code>POST /api/v1/products/search</code> 호출</li>
 * <li><b>Server:</b> 요청 유효성 검사 후 즉시 <code>202 Accepted</code>와 함께 <code>correlationId</code> 발급</li>
 * <li><b>Client:</b> 전달받은 ID를 기반으로 <b>WebSocket(STOMP)</b> 채널 구독</li>
 * <li><b>Internal:</b> Gemini 분석 → 쇼핑몰 API 호출 → 데이터 정규화(ACL) 수행</li>
 * <li><b>Server:</b> 작업 완료 시 구독 중인 채널로 최종 결과물 <b>Push</b></li>
 * </ol>
 */
@Tag(name = "Product Search", description = "AI 기반 비동기 상품 검색 및 실시간 결과 푸시 API")
@RequestMapping("/api/v1/products")
public interface ProductSearchControllerDocs {

    /**
     * <h3>[비동기] 자연어 기반 상품 검색 요청</h3>
     * <p>사용자의 자연어 입력(예: "10만원 이하의 캠핑용 경량 체어")을 분석하여 최적화된 제휴 링크 목록을 생성합니다.</p>
     * * <h4>📡 WebSocket(STOMP) 구독 상세 가이드</h4>
     * <ul>
     * <li><b>Broker Endpoint:</b> <code>/ws-stomp</code></li>
     * <li><b>성공 시 데이터 수신 (Success):</b>
     * <br/> - Path: <code>/topic/products.{correlationId}</code>
     * <br/> - Payload: <code>List&lt;ProductResponse&gt;</code> (JSON 배열)
     * </li>
     * <li><b>장애 발생 시 알림 (Error):</b>
     * <br/> - Path: <code>/topic/errors.{correlationId}</code>
     * <br/> - Payload: <code>String</code> (에러 메시지 문구)
     * </li>
     * </ul>
     *
     * @param request 검색 쿼리, 대상 몰, 사용자 제휴 ID를 포함한 객체
     * @return 202 Accepted - 작업이 정상적으로 큐(MQ)에 적재되었음을 의미
     */
    @Operation(
            summary = "상품 검색 파이프라인 가동",
            description = "자연어 쿼리를 수신하여 AI 분석 및 상품 수집 프로세스를 시작합니다. 결과는 개별 WebSocket 채널로 전송됩니다."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "202",
                    description = "작업 접수 성공. 클라이언트는 즉시 WebSocket 구독을 시작해야 합니다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ProductSearchResponse.class),
                            examples = @ExampleObject(
                                    name = "정상 접수 예시",
                                    value = "{ \"correlationId\": \"550e8400-e29b-41d4-a716-446655440000\", \"status\": \"ACCEPTED\" }"
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "잘못된 요청 (필수 파라미터 누락, 지원하지 않는 쇼핑몰 코드 등)",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{ \"message\": \"검색어는 최소 2자 이상이어야 합니다.\", \"code\": \"INVALID_INPUT\" }")
                    )
            ),
            @ApiResponse(
                    responseCode = "500",
                    description = "서버 내부 시스템 장애 또는 메시지 브로커(RabbitMQ) 통신 실패",
                    content = @Content(mediaType = "application/json")
            )
    })
    @PostMapping("/search")
    ResponseEntity<ProductSearchResponse> search(
            @RequestBody
            @Parameter(description = "검색 조건 명세", required = true)
            ProductSearchRequest request
    );
}