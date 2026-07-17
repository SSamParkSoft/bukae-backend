package com.java.bukae.project.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReferenceCaptureUrlHydrator {

    private static final String REFERENCE_CAPTURES_KEY = "reference_captures";
    private static final String IMAGE_PATH_KEY = "image_path";
    private static final String IMAGE_URL_KEY = "image_url";

    private final ProjectStorageAssetService projectStorageAssetService;
    private final ReferenceCaptureUrlPathResolver pathResolver;

    public Map<String, Object> hydrateReferenceCaptureUrls(
            Map<String, Object> payload,
            UUID projectId,
            UUID generationRequestId
    ) {
        if (payload == null || payload.isEmpty()) {
            return Map.of();
        }
        Object hydrated = hydrateValue(payload, projectId, generationRequestId);
        if (hydrated instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    result.put(entry.getKey().toString(), entry.getValue());
                }
            }
            return result;
        }
        return Map.of();
    }

    private Object hydrateValue(Object value, UUID projectId, UUID generationRequestId) {
        if (value instanceof Map<?, ?> map) {
            return hydrateMap(map, projectId, generationRequestId);
        }
        if (value instanceof List<?> list) {
            return list.stream()
                    .map(item -> hydrateValue(item, projectId, generationRequestId))
                    .toList();
        }
        return value;
    }

    private Map<String, Object> hydrateMap(Map<?, ?> source, UUID projectId, UUID generationRequestId) {
        Map<String, Object> hydrated = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            String key = entry.getKey().toString();
            Object value = entry.getValue();
            if (REFERENCE_CAPTURES_KEY.equals(key) && value instanceof List<?> captures) {
                hydrated.put(key, hydrateReferenceCaptures(captures, projectId, generationRequestId));
            } else {
                hydrated.put(key, hydrateValue(value, projectId, generationRequestId));
            }
        }
        return hydrated;
    }

    private List<Object> hydrateReferenceCaptures(
            List<?> captures,
            UUID projectId,
            UUID generationRequestId
    ) {
        List<Object> hydrated = new ArrayList<>();
        for (Object capture : captures) {
            if (!(capture instanceof Map<?, ?> map)) {
                hydrated.add(capture);
                continue;
            }
            Map<String, Object> captureMap = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    captureMap.put(entry.getKey().toString(), entry.getValue());
                }
            }
            String imagePath = stringValue(captureMap.get(IMAGE_PATH_KEY));
            boolean hasExplicitPath = StringUtils.hasText(imagePath);
            if (hasExplicitPath && !pathResolver.isExpectedObjectPath(imagePath, projectId, generationRequestId)) {
                captureMap.remove(IMAGE_URL_KEY);
                hydrated.add(captureMap);
                continue;
            }
            if (!hasExplicitPath) {
                imagePath = pathResolver.resolve(
                                stringValue(captureMap.get(IMAGE_URL_KEY)),
                                projectId,
                                generationRequestId
                        )
                        .orElse("");
            }
            if (StringUtils.hasText(imagePath)) {
                String signedUrl = projectStorageAssetService.createSignedAssetUrl(imagePath);
                if (StringUtils.hasText(signedUrl)) {
                    captureMap.put(IMAGE_PATH_KEY, imagePath);
                    captureMap.put(IMAGE_URL_KEY, signedUrl);
                } else {
                    captureMap.remove(IMAGE_URL_KEY);
                }
            } else {
                captureMap.remove(IMAGE_URL_KEY);
            }
            hydrated.add(captureMap);
        }
        return hydrated;
    }

    private String stringValue(Object value) {
        return value != null ? value.toString().trim() : "";
    }
}
