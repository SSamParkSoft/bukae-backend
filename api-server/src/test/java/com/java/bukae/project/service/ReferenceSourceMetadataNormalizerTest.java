package com.java.bukae.project.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.dto.response.ReferenceSourceMetadataResponse;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

class ReferenceSourceMetadataNormalizerTest {
    private Map<String, Object> snapshot() {
        return new LinkedHashMap<>(Map.of("schemaVersion", "reference-source-metadata.v1", "collectedAt", "2026-10-27T01:00:00Z"));
    }

    @Test
    void invalidEnvelopeOmittedAndCountersAreExactNonnegativeLongs() {
        assertThat(ReferenceSourceMetadataNormalizer.normalize(Map.of())).isNull();
        var input = snapshot();
        input.put("viewCount", "0");
        input.put("likeCount", Long.MAX_VALUE);
        input.put("commentCount", new BigDecimal("1.5"));
        input.put("shareCount", true);
        input.put("saveCount", "9223372036854775808");
        input.put("providerPayload", Map.of("secret", "no"));
        assertThat(ReferenceSourceMetadataNormalizer.normalize(input)).containsEntry("viewCount", 0L)
                .containsEntry("likeCount", Long.MAX_VALUE).doesNotContainKeys("commentCount", "shareCount", "saveCount", "providerPayload");
        for (Object invalid : List.of(-1, -0.5, "-1", "1.0", Double.NaN, Double.POSITIVE_INFINITY)) {
            input.put("viewCount", invalid);
            assertThat(ReferenceSourceMetadataNormalizer.normalize(input)).doesNotContainKey("viewCount");
        }
        input.put("viewCount", "000000000000000000000001");
        assertThat(ReferenceSourceMetadataNormalizer.normalize(input)).containsEntry("viewCount", 1L);
        input.put("collectedAt", "invalid");
        assertThat(ReferenceSourceMetadataNormalizer.normalize(input)).isNull();
    }

    @Test
    void boundsTextCommentsAndWhitelistsEveryNestedObject() throws Exception {
        var input = snapshot();
        input.put("caption", "c".repeat(20001));
        input.put("author", Map.of("username", "u", "avatarUrl", "secret"));
        var comments = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < 15; i++) comments.add(Map.of("text", "x".repeat(2001), "id", "c" + i,
                "likeCount", 0, "replies", List.of(Map.of("text", "private"))));
        input.put("comments", Map.of("selection", "LATEST", "limit", 999, "returnedCount", 15, "items", comments));
        input.put("hashtags", Collections.nCopies(60, "h".repeat(201)));
        var output = ReferenceSourceMetadataResponse.from(input);
        assertThat(output.caption()).hasSize(20000);
        assertThat(output.truncatedFields()).contains("caption", "hashtags");
        assertThat(output.hashtags()).hasSize(50).allMatch(tag -> tag.length() == 200);
        assertThat(output.comments().items()).hasSize(10);
        assertThat(output.comments().returnedCount()).isEqualTo(10);
        assertThat(output.comments().limit()).isEqualTo(10);
        assertThat(output.comments().items().getFirst().textTruncated()).isTrue();
        assertThat(output.comments().items().getFirst().text()).hasSize(2000);
        assertThat(output.comments().items().getFirst().likeCount()).isZero();
        assertThat(new ObjectMapper().writeValueAsString(output)).doesNotContain("avatarUrl", "replies", ":null", "providerPayload");
        assertThat(ReferenceSourceMetadataResponse.from(ReferenceSourceMetadataNormalizer.normalize(input))).isEqualTo(output);
    }

    @Test
    void jsonbInvalidOptionalStringsAreOmittedWithoutLosingSnapshot() {
        var input = snapshot();
        input.put("title", "bad" + (char) 0);
        input.put("caption", "bad" + (char) 0xD800);
        input.put("description", "bad" + (char) 0xDC00);
        input.put("author", Map.of("username", "bad" + (char) 0, "displayName", "safe"));
        input.put("hashtags", List.of("safe", "bad" + (char) 0));
        input.put("comments", Map.of("selection", "LATEST", "items", List.of(
                Map.of("text", "bad" + (char) 0), Map.of("text", "valid 😀", "id", "bad" + (char) 0xD800))));
        var output = ReferenceSourceMetadataResponse.from(input);
        assertThat(output.title()).isNull();
        assertThat(output.caption()).isNull();
        assertThat(output.description()).isNull();
        assertThat(output.author().username()).isNull();
        assertThat(output.author().displayName()).isEqualTo("safe");
        assertThat(output.hashtags()).containsExactly("safe");
        assertThat(output.comments().items()).hasSize(1);
        assertThat(output.comments().items().getFirst().text()).isEqualTo("valid 😀");
        assertThat(output.comments().items().getFirst().id()).isNull();
    }

    @Test
    void utf8SizeCapKeepsMetricsAndRejectsMalformedPublicationDates() throws Exception {
        var input = snapshot();
        input.put("viewCount", 0);
        input.put("caption", "한".repeat(20000));
        input.put("description", "한".repeat(20000));
        input.put("publishedAt", "x".repeat(20001));
        input.put("comments", Map.of("selection", "LATEST", "items", Collections.nCopies(10, Map.of("text", "한".repeat(2000)))));
        var normalized = ReferenceSourceMetadataNormalizer.normalize(input);
        assertThat(new ObjectMapper().writeValueAsBytes(normalized).length).isLessThanOrEqualTo(128 * 1024);
        assertThat(normalized).containsEntry("viewCount", 0L).doesNotContainKeys("comments", "publishedAt");
        assertThat(ReferenceSourceMetadataResponse.from(normalized).truncatedFields()).contains("comments");
    }

    @Test
    void collectedEmptyCommentsRemainDistinctFromMissing() {
        var input = snapshot();
        assertThat(ReferenceSourceMetadataResponse.from(input).comments()).isNull();
        input.put("comments", Map.of("selection", "PROVIDER_ORDER", "items", List.of()));
        assertThat(ReferenceSourceMetadataResponse.from(input).comments().returnedCount()).isZero();
        input.put("viewCountSource", "rawSecretField");
        assertThat(ReferenceSourceMetadataNormalizer.normalize(input)).doesNotContainKey("viewCountSource");
    }
}
