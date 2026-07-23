package com.java.bukae.user.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.billing.BillingCheckoutSessionRequest;
import com.java.bukae.user.dto.billing.BillingCheckoutSessionResponse;
import com.java.bukae.user.dto.billing.BillingCheckoutStatusResponse;
import com.java.bukae.user.dto.billing.OneTimePaymentConfirmRequest;
import com.java.bukae.user.dto.billing.TossBillingAuthorizationConfirmResponse;
import com.java.bukae.user.service.billing.BillingCheckoutService;
import com.java.bukae.user.service.billing.TopUpPaymentConfirmationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/v1/user/billing")
@RequiredArgsConstructor
public class TossBillingCheckoutController {
    private final BillingCheckoutService checkoutService;
    private final TopUpPaymentConfirmationService topUpPaymentConfirmationService;

    @PostMapping("/checkout-sessions")
    public ResponseEntity<BillingCheckoutSessionResponse> createSession(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader("Idempotency-Key") @NotBlank String idempotencyKey,
            @Valid @RequestBody BillingCheckoutSessionRequest request) {
        return ResponseEntity.status(201).body(checkoutService.createSession(
                principal.getId(), request.productCode(), idempotencyKey));
    }

    @GetMapping("/checkout-sessions/{checkoutSessionId}")
    public ResponseEntity<BillingCheckoutStatusResponse> getSession(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID checkoutSessionId) {
        return ResponseEntity.ok(checkoutService.getSession(principal.getId(), checkoutSessionId));
    }

    @PostMapping("/toss/payments/confirm")
    public ResponseEntity<TossBillingAuthorizationConfirmResponse> confirmOneTimePayment(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody OneTimePaymentConfirmRequest request) {
        return ResponseEntity.ok(topUpPaymentConfirmationService.confirm(principal.getId(), request));
    }
}
