package com.java.bukae.coupang.controller.docs;

import com.java.bukae.coupang.dto.CoupangProductDto;
import com.java.bukae.coupang.dto.DeepLinkRequest;
import com.java.bukae.coupang.dto.DeepLinkResponse;
import com.java.bukae.security.principal.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

import java.util.List;

@Tag(name = "Coupang API", description = "쿠팡 파트너스 연동 (딥링크 변환, 상품 검색)")
public interface CoupangControllerDocs {

    @Operation(
            summary = "수익화 딥링크(DeepLink) 변환",
            description = """
                    일반 쿠팡 상품 URL을 **파트너스 수익 창출이 가능한 단축 URL**로 변환합니다.<br>
                    요청한 사용자의 ID가 `subId`로 자동 삽입되어 수익을 추적합니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "변환 성공",
                    content = @Content(schema = @Schema(implementation = DeepLinkResponse.class))
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "잘못된 URL 형식이거나 지원하지 않는 링크",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "인증 실패 (로그인 필요)",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "500",
                    description = "쿠팡 API 호출 오류",
                    content = @Content(schema = @Schema(hidden = true))
            )
    })
    ResponseEntity<DeepLinkResponse> generateDeepLink(
            @Parameter(hidden = true) UserPrincipal principal,
            @Parameter(description = "딥링크 변환 요청 정보", required = true)
            DeepLinkRequest request
    );

    @Operation(
            summary = "키워드 상품 검색",
            description = "쿠팡에서 특정 키워드로 상품을 검색합니다. (최대 20개 반환)"
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "검색 성공",
                    content = @Content(schema = @Schema(implementation = CoupangProductDto.class))
            ),
            @ApiResponse(
                    responseCode = "500",
                    description = "쿠팡 API 호출 오류",
                    content = @Content(schema = @Schema(hidden = true))
            )
    })
    ResponseEntity<List<CoupangProductDto>> search(
            @Parameter(description = "검색할 상품 키워드", example = "게이밍 마우스", required = true)
            String keyword
    );

    @Operation(
            summary = "골드박스(일일 특가) 조회",
            description = "쿠팡의 '골드박스' 페이지에 있는 오늘의 특가 상품 리스트를 조회합니다."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "500",
                    description = "쿠팡 API 호출 오류",
                    content = @Content(schema = @Schema(hidden = true))
            )
    })
    ResponseEntity<List<CoupangProductDto>> getGoldBox();

    @Operation(
            summary = "카테고리별 베스트 상품 조회",
            description = "특정 카테고리의 실시간 랭킹(베스트) 상품을 조회합니다."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "500",
                    description = "쿠팡 API 호출 오류",
                    content = @Content(schema = @Schema(hidden = true))
            )
    })
    ResponseEntity<List<CoupangProductDto>> getBest(
            @Parameter(description = "카테고리 ID (쿠팡 기준)", example = "1018", required = true)
            int categoryId
    );
}