package com.java.bukae.security.csrf;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;

@Component
public class RefreshOriginValidator {

    @Value("${app.security.refresh.origin-check.enabled:true}")
    private boolean enabled;

    @Value("${app.security.refresh.origin-check.allow-missing:false}")
    private boolean allowMissing;

    @Value("${app.cors.allowed-origins}")
    private List<String> allowedOrigins;

    public void validate(HttpServletRequest request) {
        if (!enabled) {
            return;
        }

        String origin = request.getHeader("Origin");
        if (origin == null || origin.isBlank()) {
            origin = extractRefererOrigin(request.getHeader("Referer"));
        }

        if (origin == null || origin.isBlank()) {
            if (allowMissing) {
                return;
            }
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }

        if (!allowedOrigins.contains(origin)) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }

    private String extractRefererOrigin(String referer) {
        if (referer == null || referer.isBlank()) {
            return null;
        }
        try {
            var components = UriComponentsBuilder.fromUriString(referer).build();
            String scheme = components.getScheme();
            String host = components.getHost();
            int port = components.getPort();
            if (scheme == null || host == null) {
                return null;
            }
            return port > -1 ? scheme + "://" + host + ":" + port : scheme + "://" + host;
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }
}
