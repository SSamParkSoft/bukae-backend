package com.java.bukae.user.controller.docs;

import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.mall.MallConfigRequest;
import com.java.bukae.user.dto.mall.MallConfigResponse;
import com.java.bukae.user.dto.account.UserResponse;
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
@Tag(name = "User - Account", description = "사용자 계정 및 개인화 설정 관리")
public interface UserControllerDocs {

        @Operation(summary = "내 정보 조회 (마이페이지)", description = """
                        현재 로그인한 사용자의 **최신 프로필 정보**를 조회합니다.
                        <br>
                        <h3>🎁 반환 데이터</h3>
                        <ul>
                            <li><b>기본 정보:</b> 이메일, 이름, 프로필 이미지</li>
                            <li><b>계정 상태:</b> 활동 중(ACTIVE), 정지(BANNED) 등 멤버십 상태</li>
                        </ul>
                        """)
        ResponseEntity<UserResponse> getCurrentUser(@Parameter(hidden = true) UserPrincipal principal);

        @Operation(summary = "내 쇼핑몰 설정 목록 조회", description = """
                        사용자가 등록한 **쇼핑몰별 파트너스 설정(Tracking ID)** 목록을 반환합니다.
                        <br>
                        이 설정은 상품 검색 시 **본인의 수익 링크**로 변환하는 데 사용됩니다.
                        """)
        ResponseEntity<List<MallConfigResponse>> getMyMallConfigs(@Parameter(hidden = true) UserPrincipal principal);

        @Operation(summary = "쇼핑몰 설정 저장/수정 (Upsert)", description = """
                        특정 쇼핑몰의 트래킹 ID를 등록하거나 수정합니다.
                        <br>
                        <h3>⚙️ 동작 방식</h3>
                        <ul>
                            <li><b>신규 등록:</b> 해당 쇼핑몰 설정이 없으면 새로 생성합니다.</li>
                            <li><b>정보 갱신:</b> 이미 설정이 존재하면 트래킹 ID를 **덮어쓰기(Update)** 합니다.</li>
                        </ul>
                        """)
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "설정 저장 완료"),
                        @ApiResponse(responseCode = "400", description = "잘못된 몰 타입(MallType) 또는 필수 값 누락", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
        })
        ResponseEntity<MallConfigResponse> saveMallConfig(
                        @Parameter(hidden = true) UserPrincipal principal,
                        MallConfigRequest request);
}