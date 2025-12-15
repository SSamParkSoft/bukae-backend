package com.java.bukae.studio.controller.docs;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.studio.dto.CreateTitleRequest;
import com.java.bukae.studio.dto.CreateTitleResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

@Tag(name = "Studio - Title", description = "AI 영상 제목 및 설명 자동 생성 API")
public interface TitleControllerDocs {

    @Operation(
            summary = "AI 제목 및 설명 생성",
            description = """
                    Google Gemini를 이용하여 상품 설명과 대본 내용을 분석하고,<br>
                    **유튜브 쇼츠용 어그로성 제목**과 **유저 맞춤형 설명(프로필 링크 N번 등)**을 생성합니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "생성 성공",
                    content = @Content(schema = @Schema(implementation = CreateTitleResponse.class))
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "입력값 부족",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "인증 실패",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "500",
                    description = "AI 서비스 연동 실패",
                    content = @Content(schema = @Schema(hidden = true))
            )
    })
    ResponseEntity<CreateTitleResponse> createTitle(
            @Parameter(hidden = true) UserPrincipal userPrincipal,

            @Parameter(description = "AI 생성 요청 정보", required = true)
            CreateTitleRequest request
    );
}