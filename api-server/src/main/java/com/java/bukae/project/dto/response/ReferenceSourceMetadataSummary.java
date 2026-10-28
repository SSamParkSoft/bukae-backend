package com.java.bukae.project.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;

/** List projection deliberately excludes source text and comments. Counts are collection-time snapshots. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReferenceSourceMetadataSummary(
        String schemaVersion, String collectedAt,
        Long viewCount, Long likeCount, Long commentCount, Long shareCount, Long saveCount, String viewCountSource
) {
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Native union projections carry JSON as text; reuse the same normalization as ordinary history. */
    public static ReferenceSourceMetadataSummary fromJson(String snapshot) {
        if (snapshot == null) return null;
        try {
            return from(JSON.readValue(snapshot, new TypeReference<Map<String, Object>>() {}));
        } catch (JsonProcessingException malformedOptionalSnapshot) {
            return null;
        }
    }

    public static ReferenceSourceMetadataSummary from(Map<String, Object> snapshot) {
        var full = ReferenceSourceMetadataResponse.from(snapshot);
        return full == null ? null : new ReferenceSourceMetadataSummary(full.schemaVersion(), full.collectedAt(),
                full.viewCount(), full.likeCount(), full.commentCount(), full.shareCount(), full.saveCount(), full.viewCountSource());
    }
}
