package com.java.bukae.user.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.controller.docs.UserControllerDocs;
import com.java.bukae.user.dto.account.UserResponse;
import com.java.bukae.user.dto.account.WithdrawalCheckResponse;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.service.account.AccountWithdrawalFeatureGate;
import com.java.bukae.user.service.account.AccountWithdrawalService;
import com.java.bukae.user.service.account.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController implements UserControllerDocs {

    private final UserService userService;
    private final AccountWithdrawalService accountWithdrawalService;
    private final AccountWithdrawalFeatureGate accountWithdrawalFeatureGate;

    @Override
    @GetMapping("/me")
    public ResponseEntity<UserResponse> getCurrentUser(@AuthenticationPrincipal UserPrincipal principal) {
        log.info("[API] 내 정보 조회 요청 - ID: {}", principal.getId());
        User user = userService.getById(principal.getId());
        return ResponseEntity.ok(UserResponse.from(user));
    }

    @Override
    @GetMapping("/me/withdrawal-check")
    public ResponseEntity<WithdrawalCheckResponse> getWithdrawalCheck(
            @AuthenticationPrincipal UserPrincipal principal) {
        requireWithdrawalFeature(principal);
        return ResponseEntity.ok(accountWithdrawalService.check(principal.getId()));
    }

    @Override
    @DeleteMapping("/me")
    public ResponseEntity<WithdrawalCheckResponse> withdraw(
            @AuthenticationPrincipal UserPrincipal principal) {
        requireWithdrawalFeature(principal);
        WithdrawalCheckResponse result = accountWithdrawalService.withdraw(principal.getId());
        if (result.allowed()) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.status(409).body(result);
    }

    private void requireWithdrawalFeature(UserPrincipal principal) {
        if (!accountWithdrawalFeatureGate.allows(principal.getId())) {
            throw new com.java.bukae.exception.BusinessException(com.java.bukae.exception.ErrorCode.NOT_FOUND);
        }
    }
}
