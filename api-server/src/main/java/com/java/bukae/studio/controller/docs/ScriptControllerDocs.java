package com.java.bukae.studio.controller.docs;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.studio.dto.ScriptRequest;
import com.java.bukae.studio.dto.ScriptResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

import java.util.List;

@Tag(name = "Studio - Script", description = "AI 기반 쇼츠 대본 생성 API")
public interface ScriptControllerDocs {

    @Operation(
            summary = "대본 생성 (Stateless)",
            description = """
                    사용자가 선택한 이미지 URL 목록과 주제, 어조 설정을 받아 **AI 대본을 즉시 생성**합니다.<br>
                    DB에 저장하지 않으며, 결과값은 프론트엔드 편집용으로 사용됩니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "대본 생성 성공",
                    content = @Content(schema = @Schema(implementation = ScriptResponse.class))
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "잘못된 요청",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "인증 실패 (로그인 필요)",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "500",
                    description = "AI 서비스 연동 실패",
                    content = @Content(schema = @Schema(hidden = true))
            )
    })
    ResponseEntity<List<ScriptResponse>> generateScript(
            @Parameter(hidden = true) UserPrincipal userPrincipal,

            @Parameter(description = "대본 생성 요청 정보", required = true)
            ScriptRequest request
    );
}