package com.java.bukae.project.dto.internal.request;

import java.util.Map;

public record GenerationCompleteRequest(
        Map<String, Object> guideContent,
        String scriptContent
) {
}
