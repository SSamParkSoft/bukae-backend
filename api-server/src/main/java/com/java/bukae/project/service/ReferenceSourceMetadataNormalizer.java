package com.java.bukae.project.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.*;

/** Re-whitelists the optional AI snapshot; malformed enrichment must never reject core analysis. */
public final class ReferenceSourceMetadataNormalizer {
    public static final String SCHEMA_VERSION = "reference-source-metadata.v1";
    public static final int MAX_BYTES = 128 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> COUNTERS = Set.of("viewCount", "likeCount", "commentCount", "shareCount", "saveCount");
    private static final Set<String> SOURCE_NAMES = Set.of("playCount", "videoPlayCount", "videoViewCount", "statistics.viewCount");
    private static final Set<String> TRUNCATABLE = Set.of("title", "caption", "description", "author.id", "author.username",
            "author.displayName", "hashtags", "comments");

    private ReferenceSourceMetadataNormalizer() {}

    public static Map<String, Object> normalize(Object value) {
        if (!(value instanceof Map<?, ?> input) || !SCHEMA_VERSION.equals(input.get("schemaVersion"))) return null;
        String collectedAt = timestamp(input.get("collectedAt"), true);
        if (collectedAt == null) return null;
        Map<String, Object> output = new LinkedHashMap<>();
        Set<String> truncated = new LinkedHashSet<>();
        if (input.get("truncatedFields") instanceof List<?> supplied) {
            supplied.stream().filter(String.class::isInstance).map(String.class::cast)
                    .filter(TRUNCATABLE::contains).forEach(truncated::add);
        }
        output.put("schemaVersion", SCHEMA_VERSION);
        output.put("collectedAt", collectedAt);
        COUNTERS.forEach(key -> putCounter(input, output, key));
        if (input.get("viewCountSource") instanceof String source && SOURCE_NAMES.contains(source)) output.put("viewCountSource", source);
        text(input, output, "title", 1000, "title", truncated);
        text(input, output, "caption", 20000, "caption", truncated);
        text(input, output, "description", 20000, "description", truncated);
        putTimestamp(input, output, "publishedAt");
        if (input.get("author") instanceof Map<?, ?> author) {
            Map<String, Object> safe = new LinkedHashMap<>();
            for (String key : List.of("id", "username", "displayName")) text(author, safe, key, 500, "author." + key, truncated);
            if (!safe.isEmpty()) output.put("author", safe);
        }
        if (input.get("hashtags") instanceof List<?> tags) {
            List<String> safe = new ArrayList<>();
            for (Object tag : tags) {
                if (safe.size() == 50) { truncated.add("hashtags"); break; }
                if (tag instanceof String string && validJsonbText(string)) safe.add(bounded(string, 200, "hashtags", truncated));
            }
            output.put("hashtags", safe);
        }
        if (input.get("comments") instanceof Map<?, ?> comments
                && comments.get("selection") instanceof String selection
                && Set.of("LATEST", "PROVIDER_ORDER").contains(selection)
                && comments.get("items") instanceof List<?> items) {
            List<Map<String, Object>> safeItems = new ArrayList<>();
            for (Object item : items) {
                if (safeItems.size() == 10) { truncated.add("comments"); break; }
                if (!(item instanceof Map<?, ?> comment) || !(comment.get("text") instanceof String content) || !validJsonbText(content)) continue;
                Map<String, Object> safe = new LinkedHashMap<>();
                text(comment, safe, "id", 500, "comments", truncated);
                text(comment, safe, "authorUsername", 500, "comments", truncated);
                safe.put("text", bounded(content, 2000, "comments", truncated));
                if (content.length() > 2000 || Boolean.TRUE.equals(comment.get("textTruncated"))) safe.put("textTruncated", true);
                putCounter(comment, safe, "likeCount");
                putCounter(comment, safe, "replyCount");
                putTimestamp(comment, safe, "publishedAt");
                safeItems.add(safe);
            }
            output.put("comments", Map.of("selection", selection, "limit", 10, "returnedCount", safeItems.size(), "items", safeItems));
        }
        if (!truncated.isEmpty()) output.put("truncatedFields", new ArrayList<>(truncated));
        // UTF-8 size matters independently of Java character limits. Keep counters when text is too large.
        for (String heavy : List.of("comments", "description", "caption", "hashtags")) {
            if (jsonSize(output) <= MAX_BYTES) break;
            if (output.remove(heavy) != null) {
                truncated.add(heavy);
                output.put("truncatedFields", new ArrayList<>(truncated));
            }
        }
        return output;
    }

    private static int jsonSize(Map<String, Object> value) {
        try { return JSON.writeValueAsBytes(value).length; }
        catch (JsonProcessingException exception) { throw new IllegalStateException("normalized snapshot is not serializable", exception); }
    }

    private static void putCounter(Map<?, ?> input, Map<String, Object> output, String key) {
        Object value = input.get(key);
        if (!(value instanceof Number) && !(value instanceof String)) return;
        try {
            // Digit strings support YouTube; exact conversion rejects fractions, NaN and overflow.
            if (value instanceof String string) {
                if (!string.matches("[0-9]+")) return;
                String digits = string.replaceFirst("^0+", "");
                if (digits.length() > 19) return;
                value = digits.isEmpty() ? "0" : digits;
            }
            long count = new BigDecimal(value.toString()).longValueExact();
            if (count >= 0) output.put(key, count);
        } catch (NumberFormatException | ArithmeticException ignored) { /* Invalid optional counter is absent. */ }
    }

    private static void text(Map<?, ?> input, Map<String, Object> output, String key, int max, String path, Set<String> truncated) {
        if (input.get(key) instanceof String string && validJsonbText(string)) output.put(key, bounded(string, max, path, truncated));
    }

    // PostgreSQL JSONB rejects NUL and unpaired UTF-16 surrogates even when JSON itself escapes them.
    // Drop only the malformed optional string, so enrichment cannot abort the core transaction.
    private static boolean validJsonbText(String value) {
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (current == 0 || Character.isLowSurrogate(current)) return false;
            if (Character.isHighSurrogate(current)) {
                if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i))) return false;
            }
        }
        return true;
    }

    private static String bounded(String text, int max, String path, Set<String> truncated) {
        if (text.length() <= max) return text;
        truncated.add(path);
        int end = max;
        if (Character.isHighSurrogate(text.charAt(end - 1)) && Character.isLowSurrogate(text.charAt(end))) end--;
        return text.substring(0, end);
    }

    private static void putTimestamp(Map<?, ?> input, Map<String, Object> output, String key) {
        String timestamp = timestamp(input.get(key), false);
        if (timestamp != null) output.put(key, timestamp);
    }

    private static String timestamp(Object value, boolean requireUtc) {
        if (!(value instanceof String string) || string.length() > 100) return null;
        try {
            OffsetDateTime parsed = OffsetDateTime.parse(string);
            return requireUtc && !parsed.getOffset().equals(ZoneOffset.UTC) ? null : parsed.toInstant().toString();
        } catch (DateTimeParseException ignored) { return null; }
    }
}
