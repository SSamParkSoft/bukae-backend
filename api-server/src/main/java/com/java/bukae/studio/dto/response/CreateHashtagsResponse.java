package com.java.bukae.studio.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Arrays;
import java.util.List;

@Schema(description = "AI 최적화 해시태그 응답")
public record CreateHashtagsResponse(
        @Schema(description = "정제된 해시태그 리스트", example = "[\"이어폰추천\", \"내돈내산\", \"테크리뷰\"]")
        List<String> hashtags
) {
    /**
     * AI의 원문 결과(String)를 분석하여 List 형태로 변환하는 정적 팩토리 메서드
     * # 제거, 공백 제거, 콤마 분리 등을 자동으로 처리합니다.
     */
    public static CreateHashtagsResponse fromRawString(String rawHashtags) {
        if (rawHashtags == null || rawHashtags.isBlank()) {
            return new CreateHashtagsResponse(List.of());
        }

        List<String> cleanedTags = Arrays.stream(rawHashtags.split("[,\\s\\n]+"))
                .map(tag -> tag.replace("#", "").trim())
                .filter(tag -> !tag.isBlank())
                .distinct() // 중복 태그 제거
                .toList();

        return new CreateHashtagsResponse(cleanedTags);
    }
}
