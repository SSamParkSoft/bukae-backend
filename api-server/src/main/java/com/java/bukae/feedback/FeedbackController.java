package com.java.bukae.feedback;

import com.java.bukae.exception.ErrorCode;
import com.java.bukae.exception.ErrorResponse;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/feedback")
public class FeedbackController {
    private final ObjectProvider<FeedbackQueue> queues;

    public FeedbackController(ObjectProvider<FeedbackQueue> queues) {
        this.queues = queues;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> submit(@AuthenticationPrincipal UserPrincipal principal,
                                       @RequestHeader("X-Feedback-Owner-Id") String storedOwner,
                                       @RequestHeader("Idempotency-Key") String draftKey,
                                       @RequestBody FeedbackRequest request) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        // The header identifies the locally queued draft. Only the authenticated principal determines DB ownership.
        if (!principal.getId().equals(uuid("X-Feedback-Owner-Id", storedOwner))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        UUID key = uuid("Idempotency-Key", draftKey);
        FeedbackRequest draft = request.normalized();
        FeedbackQueue queue = queues.getIfAvailable();
        if (queue == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        queue.accept(new FeedbackEntry(principal.getId(), key, draft.category(), draft.areas(),
                draft.message(), draft.sourcePage(), Instant.now()));
        return ResponseEntity.accepted().build();
    }

    private static UUID uuid(String field, String value) {
        try {
            UUID parsed = UUID.fromString(value);
            if (parsed.toString().equalsIgnoreCase(value)) {
                return parsed;
            }
        } catch (IllegalArgumentException ignored) {
            // Map malformed and non-canonical UUIDs to the same field error, without echoing the supplied value.
        }
        throw new FeedbackRequest.InvalidField(field, "올바른 UUID가 필요합니다.");
    }

    @ExceptionHandler(FeedbackRequest.InvalidField.class)
    ResponseEntity<ErrorResponse> invalid(FeedbackRequest.InvalidField ex, HttpServletRequest request) {
        ErrorResponse error = ErrorResponse.of(ErrorCode.INVALID_INPUT_VALUE);
        error.setPath(request.getRequestURI());
        error.setValidationErrors(Map.of(ex.field, ex.getMessage()));
        return ResponseEntity.badRequest().body(error);
    }

    // Malformed feedback can contain private free text. Keep Jackson's input and nested errors out of server logs.
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> unreadable(HttpServletRequest request) {
        ErrorResponse error = ErrorResponse.of(ErrorCode.INVALID_INPUT_VALUE);
        error.setPath(request.getRequestURI());
        return ResponseEntity.badRequest().body(error);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ErrorResponse> unavailableOrDenied(ResponseStatusException ex, HttpServletRequest request) {
        HttpStatus status = HttpStatus.valueOf(ex.getStatusCode().value());
        var response = ResponseEntity.status(status);
        if (status == HttpStatus.SERVICE_UNAVAILABLE) {
            response.header(HttpHeaders.RETRY_AFTER, "5");
        }
        String message = switch (status) {
            case UNAUTHORIZED -> "로그인이 필요합니다.";
            case FORBIDDEN -> "작성한 계정으로 다시 시도해 주세요.";
            case CONFLICT -> "이 요청 키로 다른 의견이 이미 접수되었습니다.";
            default -> "잠시 뒤 다시 접수할 수 있어요.";
        };
        return response.body(ErrorResponse.builder().timestamp(LocalDateTime.now()).status(status.value())
                .code("FEEDBACK_" + status.value()).error(status.getReasonPhrase()).message(message)
                .path(request.getRequestURI()).build());
    }
}
