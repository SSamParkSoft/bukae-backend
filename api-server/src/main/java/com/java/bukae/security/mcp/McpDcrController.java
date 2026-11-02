package com.java.bukae.security.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@ConditionalOnProperty(name = "app.mcp.auth.enabled", havingValue = "true")
public final class McpDcrController {
    private final McpDcrService service;
    private final ObjectMapper json;
    @org.springframework.beans.factory.annotation.Value("${app.mcp.reference-create-enabled:false}")
    private boolean createEnabled;
    public McpDcrController(McpDcrService service, ObjectMapper json) { this.service = service; this.json = json; }

    @PostMapping(value = "/oauth2/register", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> register(@RequestBody(required = false) byte[] body) {
        try {
            var reader = json.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
            var request = McpDcrRequest.parse(reader.readTree(body == null ? new byte[0] : body), createEnabled);
            return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(service.register(request));
        } catch (java.io.IOException malformed) {
            return invalid("invalid_client_metadata", "Malformed registration JSON");
        } catch (McpDcrRequest.Invalid invalid) {
            return invalid(invalid.error(), invalid.getMessage());
        } catch (McpDcrService.CapacityExceeded full) {
            return ResponseEntity.status(429).header("Retry-After", "60").cacheControl(CacheControl.noStore())
                    .body(Map.of("error", "temporarily_unavailable", "error_description", "Registration capacity reached"));
        } catch (org.springframework.dao.DataAccessException | org.springframework.transaction.TransactionException unavailable) {
            // Never serialize database/transaction exception text: it may contain stored metadata.
            return ResponseEntity.status(503).header("Retry-After", "60").cacheControl(CacheControl.noStore())
                    .body(Map.of("error", "temporarily_unavailable", "error_description", "Registration temporarily unavailable"));
        }
    }

    private ResponseEntity<Map<String, Object>> invalid(String error, String description) {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(Map.of("error", error, "error_description", description));
    }
}
