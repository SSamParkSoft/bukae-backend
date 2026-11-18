package com.java.bukae.feedback;

import java.text.Normalizer;
import java.util.List;
import java.util.Set;

public record FeedbackRequest(String category, List<String> areas, String message, String sourcePage) {
    private static final Set<String> CATEGORIES = Set.of("BUG", "IMPROVEMENT", "FEATURE_REQUEST", "OTHER");
    private static final Set<String> AREAS = Set.of("REFERENCE", "PLANNING", "PROJECTS", "ACCOUNT_BILLING",
            "CONNECTED_APPS", "OTHER");
    private static final Set<String> PAGES = Set.of("HOME", "REFERENCE", "ANALYSIS", "PLANNING", "PROJECTS",
            "MY_PAGE", "PRICING", "OTHER");

    FeedbackRequest normalized() {
        if (category == null || !CATEGORIES.contains(category)) {
            throw new InvalidField("category", "의견 유형을 선택해 주세요.");
        }
        if (areas == null || areas.isEmpty() || areas.size() > AREAS.size()
                || areas.stream().anyMatch(area -> area == null || !AREAS.contains(area))) {
            throw new InvalidField("areas", "관련 기능을 선택해 주세요.");
        }
        if (sourcePage == null || !PAGES.contains(sourcePage)) {
            throw new InvalidField("sourcePage", "작성 화면이 올바르지 않습니다.");
        }

        String text = normalizeMessage(message);
        if (text == null && ("OTHER".equals(category) || areas.contains("OTHER"))) {
            throw new InvalidField("message", "기타 의견을 한 줄로 알려주세요.");
        }
        // Checkbox order and Hangul composition must not change a replay's payload fingerprint.
        return new FeedbackRequest(category, areas.stream().distinct().sorted().toList(), text, sourcePage);
    }

    private static String normalizeMessage(String input) {
        if (input == null) {
            return null;
        }
        // Match ECMAScript trim, including NBSP and the BOM, at both ends only.
        int start = 0;
        int end = input.length();
        while (start < end && isTrimChar(input.charAt(start))) {
            start++;
        }
        while (end > start && isTrimChar(input.charAt(end - 1))) {
            end--;
        }
        if (start == end) {
            return null;
        }
        String value = Normalizer.normalize(input.substring(start, end), Normalizer.Form.NFC);
        if (value.codePointCount(0, value.length()) > 300) {
            throw new InvalidField("message", "추가 설명은 300자까지 작성할 수 있어요.");
        }
        // PostgreSQL text cannot store NUL or isolated UTF-16 surrogates. Reject them before durable acceptance.
        if (value.codePoints().anyMatch(cp -> cp == 0 || cp >= 0xD800 && cp <= 0xDFFF)) {
            throw new InvalidField("message", "저장할 수 없는 문자가 포함되어 있어요.");
        }
        return value;
    }

    private static boolean isTrimChar(char c) {
        return Character.isSpaceChar(c) || (c >= '\t' && c <= '\r') || c == '\uFEFF';
    }

    static final class InvalidField extends IllegalArgumentException {
        final String field;

        InvalidField(String field, String reason) {
            super(reason);
            this.field = field;
        }
    }
}
