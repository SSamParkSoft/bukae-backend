package com.java.bukae.product.controller.docs;

import com.java.bukae.product.dto.DeeplinkDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

import java.util.List;

@Tag(name = "Product", description = "상품 및 딥링크 관련 API")
public interface DeeplinkControllerDocs {

        @Operation(summary = "쿠팡 딥링크 변환", description = """
                        쿠팡 파트너스 API를 이용하여 일반 상품 URL을 트래킹 코드가 포함된 딥링크로 변환합니다.
                        <br>
                        <ul>
                            <li>입력된 쿠팡 URL 리스트를 일괄 변환합니다.</li>
                            <li>변환된 링크는 구매 발생 시 수익 창출이 가능한 파트너스 링크입니다.</li>
                            <li>유효하지 않은 URL이 포함된 경우, 해당 항목만 제외되거나 에러가 발생할 수 있습니다.</li>
                        </ul>
                        """)
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "변환 성공", content = @Content(schema = @Schema(implementation = DeeplinkDto.Response.class))),
                        @ApiResponse(responseCode = "400", description = "잘못된 요청 (URL 형식 오류 등)", content = @Content),
                        @ApiResponse(responseCode = "401", description = "인증 실패 (JWT 토큰 누락 또는 만료)", content = @Content),
                        @ApiResponse(responseCode = "429", description = "API 호출 한도 초과 (잠시 후 다시 시도)", content = @Content),
                        @ApiResponse(responseCode = "500", description = "서버 내부 오류 또는 외부 API 장애", content = @Content)
        })
        ResponseEntity<List<DeeplinkDto.Response>> generateDeeplink(
                        @RequestBody(description = "변환할 쿠팡 URL 목록 및 SubID", required = true) DeeplinkDto.Request request);
}
