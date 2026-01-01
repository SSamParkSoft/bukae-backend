package com.java.bukae.user.controller.docs;

import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.MallConfigRequest;
import com.java.bukae.user.dto.MallConfigResponse;
import com.java.bukae.user.dto.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

import java.util.List;

/**
 * [사용자 API 명세서]
 * <p>
 * 사용자 정보 조회, 쇼핑몰 설정 관리 등 회원 관련 API 스펙을 정의합니다.
 * </p>
 */
@Tag(name = "User - Account & Settings", description = "사용자 정보 조회 및 몰 설정 관리")
public interface UserControllerDocs {

        @Operation(summary = "내 정보 조회 (마이페이지)", description = "로그인한 사용자의 최신 프로필 정보를 DB 에서 실시간 조회합니다.")
        ResponseEntity<UserResponse> getCurrentUser(@Parameter(hidden = true) UserPrincipal principal);

        @Operation(summary = "내 쇼핑몰 트래킹 ID 설정 리스트 조회", description = "사용자가 등록한 알리익스프레스, 쿠팡 등의 트래킹 ID 설정 목록을 반환합니다.")
        ResponseEntity<List<MallConfigResponse>> getMyMallConfigs(@Parameter(hidden = true) UserPrincipal principal);

        @Operation(summary = "쇼핑몰 트래킹 ID 설정 저장/수정", description = """
                        특정 쇼핑몰의 트래킹 ID를 저장합니다.
                        - 기존 설정이 없으면 **신규 등록**합니다.
                        - 기존 설정이 있으면 **최신 정보로 갱신(Update)**합니다.
                        """)
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "저장/수정 성공"),
                        @ApiResponse(responseCode = "400", description = "잘못된 요청 (몰 타입 오류 등)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
        })
        ResponseEntity<MallConfigResponse> saveMallConfig(
                        @Parameter(hidden = true) UserPrincipal principal,
                        MallConfigRequest request);
}