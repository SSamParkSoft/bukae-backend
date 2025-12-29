package com.java.bukae.user.controller;

import com.java.bukae.product.entity.MallType;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.controller.docs.UserControllerDocs;
import com.java.bukae.user.dto.MallConfigRequest;
import com.java.bukae.user.dto.MallConfigResponse;
import com.java.bukae.user.dto.UserResponse;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.service.UserMallConfigService;
import com.java.bukae.user.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController implements UserControllerDocs {

    private final UserService userService;
    private final UserMallConfigService userMallConfigService;

    @Override
    @GetMapping("/me")
    public ResponseEntity<UserResponse> getCurrentUser(@AuthenticationPrincipal UserPrincipal principal) {
        log.info("👤 [API] 내 정보 조회 요청 - ID: {}", principal.getId());
        User user = userService.getById(principal.getId());
        return ResponseEntity.ok(UserResponse.from(user));
    }

    @Override
    @GetMapping("/me/mall-configs")
    public ResponseEntity<List<MallConfigResponse>> getMyMallConfigs(@AuthenticationPrincipal UserPrincipal principal) {
        log.info("🛒 [API] 내 쇼핑몰 설정 조회 - ID: {}", principal.getId());
        return ResponseEntity.ok(userMallConfigService.getConfigsByUserId(principal.getId()));
    }

    @Override
    @PostMapping("/me/mall-configs")
    public ResponseEntity<MallConfigResponse> saveMallConfig(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody @Valid MallConfigRequest request) {

        log.info("💾 [API] 쇼핑몰 설정 저장/수정 요청 - ID: {}, Mall: {}", principal.getId(), request.mallType());

        // 🚩 핵심: 컨트롤러에서 Enum 변환이나 필드 추출을 하지 않고 DTO를 통째로 넘기거나,
        // 최소한의 조립만 수행하여 서비스에 위임합니다.
        MallConfigResponse response = userMallConfigService.saveOrUpdateConfig(principal.getId(), request);

        return ResponseEntity.ok(response);
    }
}