package com.java.bukae.user.controller.docs;

import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.auth.LoginRequest;
import com.java.bukae.user.dto.auth.TokenResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;

/**
 * [인증 API 명세서]
 * <p>
 * Access Token 재발급, 로그아웃 등 인증/인가 관련 API 스펙을 정의합니다.
 * </p>
 */
@Tag(name = "User - Auth", description = "사용자 인증 및 보안 관리 (토큰 발급/갱신/폐기)")
public interface AuthControllerDocs {

        @Operation(summary = "테스트 계정 로그인", description = """
                        사전 프로비저닝된 단일 ACTIVE 테스트 사용자에 대해 로그인하고 JWT와 refresh cookie를 발급합니다.
                        응답 본문에는 access token만 포함되며 refresh token은 HttpOnly cookie로만 내려갑니다.
                        """)
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "로그인 성공", content = @Content(mediaType = "application/json", schema = @Schema(implementation = TokenResponse.class))),
                        @ApiResponse(responseCode = "400", description = "입력값 오류", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
                        @ApiResponse(responseCode = "401", description = "인증 실패", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
        })
        ResponseEntity<TokenResponse> login(LoginRequest request, HttpServletRequest httpRequest,
                        HttpServletResponse response);

        @Operation(summary = "액세스 토큰 재발급 (RTR 적용)", description = """
                        기존 Access Token이 만료되었을 때, **Refresh Token**을 검증하여 새 Access Token을 발급합니다.

                        ### 🛡️ 보안 정책: RTR (Refresh Token Rotation)
                        1. **일회용 원칙:** 사용된 Refresh Token은 즉시 **폐기**됩니다.
                        2. **재발급:** 응답 Body에는 **새 Access Token**만 내려가고, 새 Refresh Token은 Cookie로만 갱신됩니다.
                        3. **클라이언트 조치:**
                           - Access Token: 응답 Body의 `accessToken` 사용
                           - Refresh Token: 응답 **Set-Cookie** 헤더를 통해 브라우저 쿠키(HttpOnly) 자동 갱신
                        4. **요청 방식:** Body가 아닌 **Cookie**(`refresh_token`)에 포함된 토큰을 사용합니다.
                        """)
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "토큰 재발급 성공", content = @Content(mediaType = "application/json", schema = @Schema(implementation = TokenResponse.class))),
                        @ApiResponse(responseCode = "400", description = "쿠키 누락 또는 유효하지 않은 토큰", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "Cookie Missing", summary = "쿠키 누락 예시", value = """
                                        {
                                            "timestamp": "2024-12-17 20:50:00",
                                            "status": 400,
                                            "code": "C005",
                                            "error": "Bad Request",
                                            "message": "리프레시 토큰이 존재하지 않습니다.",
                                            "path": "/api/v1/auth/refresh"
                                        }
                                        """))),
                        @ApiResponse(responseCode = "401", description = "인증 실패 (만료/위조/재사용된 토큰 -> 강제 로그아웃 필요)", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class), examples = @ExampleObject(name = "Token Expired", summary = "리프레시 토큰 만료 예시", value = """
                                        {
                                            "timestamp": "2024-12-17 20:51:00",
                                            "status": 401,
                                            "code": "A002",
                                            "error": "Unauthorized",
                                            "message": "Refresh Token이 만료되었습니다. 다시 로그인해주세요.",
                                            "path": "/api/v1/auth/refresh"
                                        }
                                        """))),
                        @ApiResponse(responseCode = "404", description = "사용자 정보 불일치 (토큰은 유효하나 회원이 DB에 없음)", content = @Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))
        })
        ResponseEntity<TokenResponse> refreshToken(HttpServletRequest request, HttpServletResponse response);

        @Operation(summary = "로그아웃 (토큰 폐기)", description = """
                        서버 DB에 저장된 **Refresh Token을 삭제**하여 세션을 무효화하고, 브라우저의 쿠키를 정리합니다.

                        ### 🛠️ 후속 조치
                        1. 서버 측: DB의 `refresh_tokens` 테이블에서 해당 유저 데이터 삭제
                        2. 클라이언트 측: 로컬의 Access Token 파기 및 로그인 페이지로 이동
                        """)
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "204", description = "로그아웃 성공"),
                        @ApiResponse(responseCode = "401", description = "인증되지 않은 사용자의 접근")
        })
        ResponseEntity<Void> logout(
                        @Schema(hidden = true) UserPrincipal principal,
                        HttpServletRequest request,
                        HttpServletResponse response);
}
