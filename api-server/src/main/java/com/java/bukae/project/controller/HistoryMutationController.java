package com.java.bukae.project.controller;

import com.java.bukae.project.dto.request.HistoryBatchMutationRequest;
import com.java.bukae.project.dto.request.HistoryMutationRequest;
import com.java.bukae.project.dto.response.HistoryMutationBatchResponse;
import com.java.bukae.project.dto.response.HistoryMutationItemResponse;
import com.java.bukae.project.service.HistoryMutationService;
import com.java.bukae.security.principal.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/history/items")
@RequiredArgsConstructor
public class HistoryMutationController {

    private final HistoryMutationService historyMutationService;

    @PatchMapping("/{itemType}/{itemId}")
    public ResponseEntity<HistoryMutationItemResponse> mutateSingle(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String itemType,
            @PathVariable String itemId,
            @RequestBody(required = false) HistoryMutationRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        return ResponseEntity.ok(historyMutationService.mutateSingle(
                principal.getId(), itemType, itemId, request, idempotencyKey));
    }

    @PatchMapping
    public ResponseEntity<HistoryMutationBatchResponse> mutateBatch(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody(required = false) HistoryBatchMutationRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        return ResponseEntity.ok(historyMutationService.mutateBatch(principal.getId(), request, idempotencyKey));
    }
}
