package com.java.bukae.observability.controller;

import com.java.bukae.observability.dto.AiObservabilityEventIngestRequest;
import com.java.bukae.observability.service.AiObservabilityEventRecorder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/internal/observability")
public class ObservabilityInternalController {

    private static final String INTERNAL_TOKEN_HEADER = "X-Bukae-Internal-Token";

    private final AiObservabilityEventRecorder aiObservabilityEventRecorder;

    @Value("${app.internal.worker-progress-token:}")
    private String workerProgressToken;

    @PostMapping("/ai-events")
    public ResponseEntity<Void> ingestAiEvent(
            @RequestHeader(name = INTERNAL_TOKEN_HEADER, required = false) String internalToken,
            @RequestBody AiObservabilityEventIngestRequest request
    ) {
        ResponseEntity<Void> rejected = rejectInvalidInternalToken(internalToken);
        if (rejected != null) {
            return rejected;
        }

        boolean created = aiObservabilityEventRecorder.record(request);
        log.info("AI observability event 수신 완료: event_name={} prompt={} model={} created={}",
                request.eventName(), request.promptName(), request.modelName(), created);
        return created ? ResponseEntity.status(HttpStatus.CREATED).build() : ResponseEntity.noContent().build();
    }

    private ResponseEntity<Void> rejectInvalidInternalToken(String internalToken) {
        if (!StringUtils.hasText(workerProgressToken)) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        if (!workerProgressToken.equals(internalToken)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return null;
    }
}
