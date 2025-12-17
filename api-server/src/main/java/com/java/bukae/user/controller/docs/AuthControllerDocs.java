package com.java.bukae.user.controller.docs;

import com.java.bukae.user.dto.RefreshTokenRequest;
import com.java.bukae.user.dto.TokenResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

@Tag(name = "Auth API", description = "인증 관리 (토큰 재발급)")
public interface AuthControllerDocs {

    @Operation(
            summary = "액세스 토큰 재발급",
            description = """
                    기존 Access Token이 만료되었을 때, **Refresh Token**을 이용하여 새로운 Access Token과 Refresh Token을 발급받습니다.<br>
                    Refresh Token 조차 만료되었다면 401 에러가 발생하며, 이 경우 사용자는 다시 로그인해야 합니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "토큰 재발급 성공",
                    content = @Content(schema = @Schema(implementation = TokenResponse.class))
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "잘못된 요청 (Refresh Token 누락 또는 형식 오류)",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "인증 실패 (Refresh Token 만료됨, 위조됨, 또는 DB에 없음)",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "사용자 정보 없음 (토큰 소유자를 찾을 수 없음)",
                    content = @Content(schema = @Schema(hidden = true))
            )
    })
    ResponseEntity<TokenResponse> refreshToken(
            @Parameter(description = "Refresh Token 요청 객체", required = true)
            RefreshTokenRequest request
    );
}