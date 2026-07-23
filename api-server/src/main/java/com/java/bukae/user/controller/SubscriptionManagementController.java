package com.java.bukae.user.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.billing.SubscriptionManagementResponse;
import com.java.bukae.user.dto.billing.SubscriptionRefundQuoteResponse;
import com.java.bukae.user.dto.billing.SubscriptionRefundRequest;
import jakarta.validation.Valid;
import com.java.bukae.user.service.billing.BillingPaymentMethodRemovalService;
import com.java.bukae.user.service.billing.SubscriptionManagementService;
import com.java.bukae.user.service.subscription.SubscriptionRefundQuoteService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/user/billing")
@RequiredArgsConstructor
public class SubscriptionManagementController {
    private final SubscriptionManagementService managementService;
    private final SubscriptionRefundQuoteService refundQuoteService;

    @GetMapping("/subscription")
    public ResponseEntity<SubscriptionManagementResponse> current(
            @AuthenticationPrincipal UserPrincipal principal) {
        SubscriptionManagementResponse response = managementService.current(principal.getId());
        return response == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(response);
    }

    @PostMapping("/subscriptions/{subscriptionId}/cancel")
    public ResponseEntity<SubscriptionManagementResponse> cancel(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID subscriptionId) {
        return ResponseEntity.ok(managementService.cancel(principal.getId(), subscriptionId));
    }

    @PostMapping("/subscriptions/{subscriptionId}/resume")
    public ResponseEntity<SubscriptionManagementResponse> resume(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID subscriptionId) {
        return ResponseEntity.ok(managementService.resume(principal.getId(), subscriptionId));
    }

    @DeleteMapping("/payment-methods/{paymentMethodId}")
    public ResponseEntity<BillingPaymentMethodRemovalService.RemovalResult> removePaymentMethod(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID paymentMethodId) {
        return ResponseEntity.ok(managementService.removePaymentMethod(principal.getId(), paymentMethodId));
    }

    @PostMapping("/subscriptions/{subscriptionId}/refund")
    public ResponseEntity<SubscriptionManagementResponse> requestRefund(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID subscriptionId,
            @Valid @org.springframework.web.bind.annotation.RequestBody SubscriptionRefundRequest request) {
        return ResponseEntity.ok(managementService.requestRefund(
                principal.getId(), subscriptionId, request.expectedAmountKrw()));
    }

    @GetMapping("/subscriptions/{subscriptionId}/refund")
    public ResponseEntity<SubscriptionManagementResponse> refundStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID subscriptionId) {
        return ResponseEntity.ok(managementService.get(principal.getId(), subscriptionId));
    }

    @GetMapping("/subscriptions/{subscriptionId}/refund-quote")
    public ResponseEntity<SubscriptionRefundQuoteResponse> refundQuote(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID subscriptionId) {
        return ResponseEntity.ok(refundQuoteService.quote(principal.getId(), subscriptionId));
    }
}
