package com.java.bukae.user.controller.docs;

import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.RefreshTokenRequest;
import com.java.bukae.user.dto.TokenResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;

@Tag(name = "Auth API", description = "인증/인가 관리 (토큰 갱신 및 보안)")
public interface AuthControllerDocs {

    @Operation(
            summary = "액세스 토큰 재발급 (RTR 적용)",
            description = """
                    기존 Access Token이 만료되었을 때, **Refresh Token**을 검증하여 새로운 토큰 쌍을 발급합니다.
                    
                    ### 🛡️ 보안 정책: RTR (Refresh Token Rotation)
                    1. **일회용 원칙:** 사용된 Refresh Token은 즉시 **폐기**됩니다.
                    2. **재발급:** 응답으로 **새 Access Token**과 **새 Refresh Token**이 모두 내려갑니다.
                    3. **클라이언트 조치:** 반드시 로컬 스토리지(또는 쿠키)의 **두 토큰을 모두 갱신**해야 합니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "토큰 재발급 성공",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = TokenResponse.class)
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "잘못된 요청 (Body 누락 또는 형식 오류)",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class),
                            examples = @ExampleObject(
                                    name = "Body Missing",
                                    summary = "요청 본문 누락 예시",
                                    value = """
                                            {
                                                "timestamp": "2024-12-17 20:50:00",
                                                "status": 400,
                                                "code": "C001",
                                                "error": "Bad Request",
                                                "message": "요청 본문(refreshToken)은 필수입니다.",
                                                "path": "/api/v1/auth/refresh"
                                            }
                                            """
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "인증 실패 (만료/위조/재사용된 토큰 -> 강제 로그아웃 필요)",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class),
                            examples = @ExampleObject(
                                    name = "Token Expired",
                                    summary = "리프레시 토큰 만료 예시",
                                    value = """
                                            {
                                                "timestamp": "2024-12-17 20:51:00",
                                                "status": 401,
                                                "code": "A002",
                                                "error": "Unauthorized",
                                                "message": "Refresh Token이 만료되었습니다. 다시 로그인해주세요.",
                                                "path": "/api/v1/auth/refresh"
                                            }
                                            """
                            )
                    )
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "사용자 정보 불일치 (토큰은 유효하나 회원이 DB에 없음)",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponse.class)
                    )
            )
    })
    ResponseEntity<TokenResponse> refreshToken(
            @RequestBody(
                    description = "리프레시 토큰 요청 데이터",
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = RefreshTokenRequest.class),
                            examples = @ExampleObject(
                                    name = "Valid Request",
                                    summary = "정상 요청 예시",
                                    value = """
                                            {
                                              "refreshToken": "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ..."
                                            }
                                            """
                            )
                    )
            )
            RefreshTokenRequest request
    );

    @Operation(
            summary = "로그아웃 (토큰 폐기)",
            description = """
                    서버 DB에 저장된 **Refresh Token을 삭제**하여 세션을 무효화하고, 브라우저의 쿠키를 정리합니다.
                    
                    ### 🛠️ 후속 조치
                    1. 서버 측: DB의 `refresh_tokens` 테이블에서 해당 유저 데이터 삭제
                    2. 클라이언트 측: 로컬의 Access Token 파기 및 로그인 페이지로 이동
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "로그아웃 성공"),
            @ApiResponse(responseCode = "401", description = "인증되지 않은 사용자의 접근")
    })
    ResponseEntity<Void> logout(
            @Schema(hidden = true) UserPrincipal principal,
            HttpServletRequest request,
            HttpServletResponse response
    );
}