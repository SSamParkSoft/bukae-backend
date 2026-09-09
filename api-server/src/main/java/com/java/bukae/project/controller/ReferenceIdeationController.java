package com.java.bukae.project.controller;

import com.java.bukae.project.ideation.CreateReferenceIdeationRequest;
import com.java.bukae.project.ideation.ReferenceIdeationHistoryResponse;
import com.java.bukae.project.ideation.ReferenceIdeationResponse;
import com.java.bukae.project.ideation.ReferenceIdeationService;
import com.java.bukae.project.ideation.ReferenceIdeationArtifactUnlockResponse;
import com.java.bukae.project.ideation.ReferenceIdeationArtifactUnlockService;
import com.java.bukae.project.dto.request.ReferenceArtifactUnlockRequest;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.validation.Validator;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reference-ideations")
public class ReferenceIdeationController {
    private final ReferenceIdeationService service;
    private final ReferenceIdeationArtifactUnlockService artifactUnlockService;
    private final ObjectReader requestReader;
    private final ObjectReader artifactUnlockRequestReader;
    private final Validator validator;

    public ReferenceIdeationController(ReferenceIdeationService service,
                                       ReferenceIdeationArtifactUnlockService artifactUnlockService,
                                       ObjectMapper mapper, Validator validator) {
        this.service = service;
        this.artifactUnlockService = artifactUnlockService;
        this.validator = validator;
        // Keep the new request closed without changing the legacy Jackson contract.
        this.requestReader = mapper.readerFor(CreateReferenceIdeationRequest.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        this.artifactUnlockRequestReader = mapper.readerFor(ReferenceArtifactUnlockRequest.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @PostMapping
    public ResponseEntity<ReferenceIdeationResponse> create(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody JsonNode body
    ) {
        UUID userId = owner(principal);
        CreateReferenceIdeationRequest request;
        try {
            request = requestReader.readValue(body);
        } catch (IOException exception) {
            throw new BusinessException(ErrorCode.REFERENCE_IDEATION_SELECTION_INVALID);
        }
        if (request == null || !validator.validate(request).isEmpty()
                || request.sources().stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(ErrorCode.REFERENCE_IDEATION_SELECTION_INVALID);
        }
        return ResponseEntity.accepted().body(service.admit(userId, request, idempotencyKey));
    }

    @GetMapping("/{referenceIdeationId}")
    public ReferenceIdeationResponse get(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String referenceIdeationId
    ) {
        return service.getOwned(owner(principal), parseId(referenceIdeationId));
    }

    @GetMapping
    public ReferenceIdeationHistoryResponse history(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset
    ) {
        UUID userId = owner(principal);
        if (limit < 1 || limit > 100 || offset < 0) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return service.listOwned(userId, limit, offset);
    }

    @PostMapping("/{referenceIdeationId}/artifacts/unlock")
    public ResponseEntity<ReferenceIdeationArtifactUnlockResponse> unlockArtifact(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String referenceIdeationId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody JsonNode body
    ) {
        UUID userId = owner(principal);
        if (body == null || !body.isObject()
                || !body.has("artifactType")
                || !body.get("artifactType").isTextual()
                || !("PROMPT".equals(body.get("artifactType").textValue())
                || "REPORT".equals(body.get("artifactType").textValue()))) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        ReferenceArtifactUnlockRequest request;
        try {
            request = artifactUnlockRequestReader.readValue(body);
        } catch (IOException | RuntimeException exception) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        if (request == null || !validator.validate(request).isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return ResponseEntity.ok(artifactUnlockService.unlockArtifact(
                userId, parseId(referenceIdeationId), request, idempotencyKey));
    }

    private UUID owner(UserPrincipal principal) {
        if (principal == null) throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
        return principal.getId();
    }

    private UUID parseId(String value) {
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) return id;
        } catch (IllegalArgumentException ignored) {
            // Return the same public validation error for malformed and abbreviated UUIDs.
        }
        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
    }
}
