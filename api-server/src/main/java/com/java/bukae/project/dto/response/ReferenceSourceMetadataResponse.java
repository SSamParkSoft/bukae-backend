package com.java.bukae.project.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.service.ReferenceSourceMetadataNormalizer;
import java.util.List;
import java.util.Map;

/** Bounded source snapshot; absent source fields never become invented zeroes or null JSON properties. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReferenceSourceMetadataResponse(
        String schemaVersion, String collectedAt,
        Long viewCount, Long likeCount, Long commentCount, Long shareCount, Long saveCount,
        String viewCountSource, String title, String caption, String description, String publishedAt,
        Author author, List<String> hashtags, Comments comments, List<String> truncatedFields
) {
    private static final ObjectMapper JSON = new ObjectMapper();

    public static ReferenceSourceMetadataResponse from(Map<String, Object> snapshot) {
        Map<String, Object> safe = ReferenceSourceMetadataNormalizer.normalize(snapshot);
        return safe == null ? null : JSON.convertValue(safe, ReferenceSourceMetadataResponse.class);
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Author(String id, String username, String displayName) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Comments(String selection, int limit, int returnedCount, List<Comment> items) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Comment(String id, String text, Long likeCount, Long replyCount, String publishedAt,
                          String authorUsername, Boolean textTruncated) {}
}
