package com.java.bukae.user.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.billing.BillingTransactionDetailResponse;
import com.java.bukae.user.dto.billing.BillingTransactionPageResponse;
import com.java.bukae.user.service.billing.BillingTransactionQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/user/billing/transactions")
@RequiredArgsConstructor
public class BillingHistoryController {
    private final BillingTransactionQueryService queryService;

    @GetMapping
    public ResponseEntity<BillingTransactionPageResponse> getTransactions(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(queryService.getTransactions(principal.getId(), page, size));
    }

    @GetMapping("/{paymentTransactionId}")
    public ResponseEntity<BillingTransactionDetailResponse> getTransaction(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID paymentTransactionId) {
        return ResponseEntity.ok(queryService.getTransaction(principal.getId(), paymentTransactionId));
    }
}
