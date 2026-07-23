package com.java.bukae.user.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.billing.TossBillingAuthorizationConfirmRequest;
import com.java.bukae.user.dto.billing.TossBillingAuthorizationConfirmResponse;
import com.java.bukae.user.service.billing.TossBillingAuthorizationConfirmService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/user/billing/toss/billing-authorizations")
@RequiredArgsConstructor
public class TossBillingAuthorizationController {
    private final TossBillingAuthorizationConfirmService confirmService;

    @PostMapping("/confirm")
    public ResponseEntity<TossBillingAuthorizationConfirmResponse> confirm(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody TossBillingAuthorizationConfirmRequest request) {
        return ResponseEntity.ok(confirmService.confirm(principal.getId(), request));
    }
}
