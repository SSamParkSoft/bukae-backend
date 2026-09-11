package com.java.bukae.user.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.billing.BillingTransactionDetailResponse;
import com.java.bukae.user.dto.billing.BillingTransactionPageResponse;
import com.java.bukae.user.dto.billing.TopUpRefundQuoteResponse;
import com.java.bukae.user.dto.billing.TopUpRefundRequest;
import com.java.bukae.user.service.billing.BillingTransactionQueryService;
import com.java.bukae.user.service.purchase.TopUpRefundApplicationService;
import com.java.bukae.user.service.purchase.TopUpRefundQuoteService;
import jakarta.validation.Valid;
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
    private final TopUpRefundQuoteService topUpRefundQuoteService;
    private final TopUpRefundApplicationService topUpRefundApplicationService;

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
        topUpRefundApplicationService.reconcileIfPending(principal.getId(), paymentTransactionId);
        return ResponseEntity.ok(queryService.getTransaction(principal.getId(), paymentTransactionId));
    }

    @GetMapping("/{paymentTransactionId}/refund-quote")
    public ResponseEntity<TopUpRefundQuoteResponse> refundQuote(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID paymentTransactionId) {
        return ResponseEntity.ok(topUpRefundQuoteService.quote(principal.getId(), paymentTransactionId));
    }

    @org.springframework.web.bind.annotation.PostMapping("/{paymentTransactionId}/refund")
    public ResponseEntity<BillingTransactionDetailResponse> refund(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable UUID paymentTransactionId,
            @Valid @org.springframework.web.bind.annotation.RequestBody TopUpRefundRequest request) {
        topUpRefundApplicationService.requestRefund(
                principal.getId(), paymentTransactionId, request.expectedAmountKrw());
        return ResponseEntity.ok(queryService.getTransaction(principal.getId(), paymentTransactionId));
    }
}
