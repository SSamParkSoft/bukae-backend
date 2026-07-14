package com.java.bukae.user.controller;

import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.controller.docs.CreditControllerDocs;
import com.java.bukae.user.dto.credit.CreditAccountResponse;
import com.java.bukae.user.dto.credit.CreditHistoryResponse;
import com.java.bukae.user.dto.credit.CreditQuoteResponse;
import com.java.bukae.user.dto.credit.CreditResponse;
import com.java.bukae.user.service.credit.CreditOperation;
import com.java.bukae.user.service.credit.CreditAccountQueryService;
import com.java.bukae.user.service.credit.CreditQuoteService;
import com.java.bukae.user.service.credit.CreditService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.java.bukae.user.entity.credit.CreditHistory;
import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/v1/user/credit")
@RequiredArgsConstructor
public class CreditController implements CreditControllerDocs {

    private final CreditService creditService;
    private final CreditQuoteService creditQuoteService;
    private final CreditAccountQueryService creditAccountQueryService;

    @Override
    @GetMapping("/account")
    public ResponseEntity<CreditAccountResponse> getMyAccount(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(creditAccountQueryService.getAccount(principal.getId()));
    }

    @Override
    @GetMapping("/balance")
    public ResponseEntity<CreditResponse> getMyBalance(@AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(creditService.getSummary(principal.getId()));
    }

    @Override
    @GetMapping("/quote")
    public ResponseEntity<CreditQuoteResponse> getCreditQuote(
            @RequestParam CreditOperation operation,
            @RequestParam(required = false) Double durationSec) {
        return ResponseEntity.ok(creditQuoteService.quote(operation, durationSec));
    }

    @Override
    @GetMapping("/history")
    public ResponseEntity<Page<CreditHistoryResponse>> getMyCreditHistory(
            @AuthenticationPrincipal UserPrincipal principal,
            Pageable pageable,
            @RequestParam(required = false) LocalDateTime from) {

        Page<CreditHistory> historyPage = creditService.getHistory(principal.getId(), pageable, from);
        return ResponseEntity.ok(historyPage.map(CreditHistoryResponse::from));
    }
}
