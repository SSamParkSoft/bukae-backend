package com.java.bukae.user.controller.docs;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.account.UserResponse;
import com.java.bukae.user.dto.account.WithdrawalCheckResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

/**
 * [사용자 API 명세서]
 * <p>
 * 사용자 정보 조회 등 회원 관련 API 스펙을 정의합니다.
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

        @Operation(summary = "회원탈퇴 사전 점검")
        ResponseEntity<WithdrawalCheckResponse> getWithdrawalCheck(
                @Parameter(hidden = true) UserPrincipal principal);

        @Operation(summary = "회원탈퇴 요청")
        ResponseEntity<WithdrawalCheckResponse> withdraw(
                @Parameter(hidden = true) UserPrincipal principal,
                @Parameter(description = "탈퇴를 확인한 계정 ID") String expectedUserId);
}
