package com.java.bukae.product.controller.docs;

import com.java.bukae.product.dto.coupang.DeeplinkDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

import java.util.List;

@Tag(name = "Product - Deeplink", description = "제휴 마케팅용 딥링크/수익링크 변환 API")
public interface CoupangDeeplinkControllerDocs {

        @Operation(summary = "쿠팡 딥링크 변환", description = """
                        쿠팡 파트너스 API를 이용하여 **일반 상품 URL**을 **수익 창출형 딥링크**로 변환합니다.
                        <br>
                        <h3>🔄 변환 프로세스</h3>
                        <ul>
                            <li><b>Bulk Processing:</b> 여러 개의 URL을 한 번에 변환할 수 있습니다.</li>
                            <li><b>Affiliate Tracking:</b> 생성된 링크를 통해 구매 발생 시, <code>subId</code>를 기준으로 커미션이 집계됩니다.</li>
                            <li><b>Validation:</b> 유효하지 않은 쿠팡 URL은 자동으로 필터링되거나 에러가 반환될 수 있습니다.</li>
                        </ul>
                        """)
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "변환 성공 (변환된 딥링크 리스트 반환)", content = @Content(schema = @Schema(implementation = DeeplinkDto.Response.class))),
                        @ApiResponse(responseCode = "400", description = "잘못된 요청 (URL 형식 오류, 필수 값 누락)", content = @Content),
                        @ApiResponse(responseCode = "401", description = "인증 실패 (JWT 토큰 누락 또는 만료)", content = @Content),
                        @ApiResponse(responseCode = "429", description = "API 호출 한도 초과 (Rate Limit)", content = @Content),
                        @ApiResponse(responseCode = "500", description = "서버 내부 오류 또는 외부 파트너스 API 장애", content = @Content)
        })
        ResponseEntity<List<DeeplinkDto.Response>> generateDeeplink(
                        @RequestBody(description = "변환할 쿠팡 URL 목록 및 SubID (트래킹용)", required = true) DeeplinkDto.Request request);
}
