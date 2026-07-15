package com.java.bukae.user.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.billing.SubscriptionPurchaseRequest;
import com.java.bukae.user.dto.billing.SubscriptionPurchaseResponse;
import com.java.bukae.user.service.billing.ManualSubscriptionPurchaseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile({"local", "test"})
@RequestMapping("/api/v1/user/billing")
@RequiredArgsConstructor
public class BillingController {
    private final ManualSubscriptionPurchaseService purchaseService;

    @PostMapping("/subscriptions/purchase")
    public ResponseEntity<SubscriptionPurchaseResponse> purchaseSubscription(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody SubscriptionPurchaseRequest request) {
        return ResponseEntity.ok(purchaseService.purchase(
                principal.getId(), request.productCode(), idempotencyKey));
    }
}
