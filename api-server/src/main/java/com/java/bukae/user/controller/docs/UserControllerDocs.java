package com.java.bukae.user.controller.docs;

import com.java.bukae.security.principal.UserPrincipal; // UserPrincipal 사용
import com.java.bukae.user.dto.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

@Tag(name = "User - Account", description = "사용자 계정 정보 조회 및 관리 API")
public interface UserControllerDocs {

    @Operation(
            summary = "현재 사용자 정보 조회 (마이페이지)",
            description = """
                    Access Token을 기반으로 **DB에 저장된 최신** 사용자 상세 정보를 조회합니다.<br>
                    이 API는 토큰의 유효성 검증 외에 **DB 조회를 통해 최신 프로필 및 활성 상태를 보장**합니다.
                    """
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "조회 성공. 최신 사용자 정보 반환",
                    content = @Content(schema = @Schema(implementation = UserResponse.class))
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = "인증 실패 (토큰 헤더 누락, 토큰 만료, 잘못된 서명)",
                    content = @Content(schema = @Schema(hidden = true))
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "사용자 없음 (토큰의 ID에 해당하는 계정이 DB 에서 삭제됨)",
                    content = @Content(schema = @Schema(hidden = true))
            )
    })
    ResponseEntity<UserResponse> getCurrentUser(
            @Parameter(hidden = true) // Spring Security가 주입하므로 숨김 처리
            UserPrincipal principal // UserPrincipal을 사용하도록 명확히 변경
    );
}