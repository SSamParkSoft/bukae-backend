package com.java.bukae.project.controller;

import com.java.bukae.project.ideation.CreateReferenceIdeationRequest;
import com.java.bukae.project.admission.PublicAdmissionCoordinator;
import com.java.bukae.project.ideation.ReferenceIdeationHistoryResponse;
import com.java.bukae.project.ideation.ReferenceIdeationResponse;
import com.java.bukae.project.ideation.ReferenceIdeationService;
import com.java.bukae.project.ideation.ReferenceIdeationArtifactUseResponse;
import com.java.bukae.project.ideation.ReferenceIdeationArtifactUseService;
import com.java.bukae.project.dto.request.ReferenceArtifactUseRequest;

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

import static com.java.bukae.project.dto.response.ReferenceFailurePublicMapper.isV2;

@RestController
@RequestMapping("/api/v1/reference-ideations")
public class ReferenceIdeationController {
    private final ReferenceIdeationService service;
    private final PublicAdmissionCoordinator admissionCoordinator;
    private final ReferenceIdeationArtifactUseService artifactUseService;
    private final ObjectReader requestReader;
    private final ObjectReader artifactUseRequestReader;
    private final Validator validator;

    public ReferenceIdeationController(ReferenceIdeationService service,
                                       ReferenceIdeationArtifactUseService artifactUseService,
                                       ObjectMapper mapper, Validator validator, PublicAdmissionCoordinator admissionCoordinator) {
        this.service = service;
        this.admissionCoordinator = admissionCoordinator;
        this.artifactUseService = artifactUseService;
        this.validator = validator;
        // Keep the new request closed without changing the legacy Jackson contract.
        this.requestReader = mapper.readerFor(CreateReferenceIdeationRequest.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        this.artifactUseRequestReader = mapper.readerFor(ReferenceArtifactUseRequest.class)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @PostMapping
    public ResponseEntity<ReferenceIdeationResponse> create(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestBody JsonNode body,
            @RequestParam(required = false) String errorContract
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
        ReferenceIdeationResponse admitted = admissionCoordinator.admit(userId, "REFERENCE_IDEATION", idempotencyKey, request,
                () -> service.admit(userId, request, idempotencyKey, true));
        return ResponseEntity.accepted().body(admitted.forErrorContract(isV2(errorContract)));
    }

    @GetMapping("/{referenceIdeationId}")
    public ReferenceIdeationResponse get(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String referenceIdeationId,
            @RequestParam(required = false) String errorContract
    ) {
        return isV2(errorContract) ? service.getOwned(owner(principal), parseId(referenceIdeationId), true)
                : service.getOwned(owner(principal), parseId(referenceIdeationId));
    }

    @GetMapping
    public ReferenceIdeationHistoryResponse history(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String errorContract
    ) {
        UUID userId = owner(principal);
        if (limit < 1 || limit > 100 || offset < 0) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return isV2(errorContract) ? service.listOwned(userId, limit, offset, true)
                : service.listOwned(userId, limit, offset);
    }

    @PostMapping("/{commonAnalysisId}/artifacts/use")
    public ResponseEntity<ReferenceIdeationArtifactUseResponse> useArtifact(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String commonAnalysisId,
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
        ReferenceArtifactUseRequest request;
        try {
            request = artifactUseRequestReader.readValue(body);
        } catch (IOException | RuntimeException exception) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        if (request == null || !validator.validate(request).isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return ResponseEntity.ok(artifactUseService.useArtifact(
                userId, parseId(commonAnalysisId), request, idempotencyKey));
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
