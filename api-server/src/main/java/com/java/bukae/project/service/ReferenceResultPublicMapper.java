package com.java.bukae.project.service;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ReferenceResultPublicMapper {

    private ReferenceResultPublicMapper() {
    }

    public static Map<String, Object> withoutPrivateMediaIdentity(Map<String, Object> result) {
        if (result == null || result.isEmpty()) {
            return result == null ? Map.of() : Map.of();
        }
        Map<String, Object> redacted = new LinkedHashMap<>(result);
        redacted.remove("thumbnailStorageKey");
        redacted.remove("thumbnail_storage_key");
        return redacted;
    }
}
