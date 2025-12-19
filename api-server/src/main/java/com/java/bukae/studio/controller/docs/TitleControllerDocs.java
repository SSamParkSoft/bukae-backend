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

@Tag(name = "Studio - Title", description = "AI 영상 제목 자동 생성 API")
public interface TitleControllerDocs {

    @Operation(
            summary = "AI 쇼츠/릴스 제목 생성",
            description = """
                    Google Gemini를 활용하여 대본 및 상황을 분석하고,<br>
                    시청자의 클릭을 유도할 수 있는 **높은 조회수(Viral)를 겨냥한 숏폼 영상 제목**을 생성합니다.<br><br>
                    
                    **[기능 특징]**
                    * 짧고 강렬한 후킹(Hooking) 문구 생성
                    * 영상 내용에 최적화된 키워드 조합
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "제목 생성 성공",
                    content = @Content(schema = @Schema(implementation = CreateTitleResponse.class))
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "잘못된 요청 (필수 값 누락 등)",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "인증 실패 (토큰 만료/누락)",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "500",
                    description = "서버 내부 오류 (AI 모델 연동 실패 등)",
                    content = @Content(schema = @Schema(hidden = true))
            )
    })
    ResponseEntity<CreateTitleResponse> createTitle(
            @Parameter(hidden = true) UserPrincipal userPrincipal,

            @Parameter(description = "제목 생성 요청 데이터 (대본 내용, 분위기 등)", required = true)
            CreateTitleRequest request
    );
}