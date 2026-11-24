package com.java.bukae.user.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.plan.ProGiftGrantRequest;
import com.java.bukae.user.dto.plan.ProGiftGrantResponse;
import com.java.bukae.user.service.plan.ProGiftGrantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/pro-gifts")
@RequiredArgsConstructor
@Tag(name = "관리자 Pro 선물")
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class AdminProGiftController {
    private final ProGiftGrantService grants;

    @PostMapping
    @Operation(summary = "Pro 1개월 선물 지급", security = @SecurityRequirement(name = "bearerAuth"),
            description = """
                    Authorize에서 관리자 액세스 토큰을 입력합니다. 새 지급마다 새 UUID를 생성합니다.
                    예를 들어 브라우저 콘솔에서 `crypto.randomUUID()`를 실행해 값을 복사합니다.
                    응답을 받지 못했거나 결제 상태 확인 후 재시도할 때는 같은 이메일과 requestId를 사용합니다.
                    기존 지급을 재조회하면 처음 지급한 기간을 그대로 반환합니다.
                    유료 구독이나 선물 기간이 남아 있으면 남은 이용 기간 뒤에 1개월을 이어 붙입니다.
                    """)
    @ApiResponse(responseCode = "200", description = "신규 지급 또는 기존 지급 재조회")
    @ApiResponse(responseCode = "400", description = "필수값 누락 또는 잘못된 이메일·UUID 형식")
    @ApiResponse(responseCode = "401", description = "관리자 액세스 토큰 필요")
    @ApiResponse(responseCode = "403", description = "관리자 권한 없음 또는 대상 계정 비활성 상태")
    @ApiResponse(responseCode = "404", description = "등록된 대상 이메일을 찾을 수 없음")
    @ApiResponse(responseCode = "409", description = "requestId가 다른 지급에 사용되었거나 대상의 결제 상태에 확인이 필요함")
    public ProGiftGrantResponse grant(
            @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ProGiftGrantRequest request) {
        return grants.grant(principal == null ? null : principal.getId(), request);
    }
}
