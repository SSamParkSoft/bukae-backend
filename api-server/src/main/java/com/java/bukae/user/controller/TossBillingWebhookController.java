package com.java.bukae.user.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.java.bukae.user.service.billing.TossWebhookIngestionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public Toss callback endpoint. It only durably queues a minimized event. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/billing/webhooks")
public class TossBillingWebhookController {
    private final TossWebhookIngestionService ingestionService;

    @PostMapping("/toss")
    public ResponseEntity<Void> receive(
            @RequestBody JsonNode payload,
            @RequestHeader(value = "tosspayments-webhook-transmission-id", required = false) String transmissionId,
            @RequestHeader(value = "tosspayments-webhook-transmission-time", required = false) String transmissionTime,
            @RequestHeader(value = "tosspayments-webhook-transmission-retried-count", required = false) String retriedCount) {
        ingestionService.ingest(payload, transmissionId, transmissionTime, retriedCount);
        return ResponseEntity.ok().build();
    }
}
