package com.java.bukae.studio.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "영상 제목 및 설명 생성 응답 DTO")
public record CreateTitleResponse(

        @Schema(description = "AI가 생성한 어그로성 제목", example = "🔥 노이즈 캔슬링 끝판왕 등장! (광고 아님)")
        String title,

        @Schema(description = "유저 맞춤형 영상 설명 (순번 포함)", example = "자세한 정보는 프로필 링크 7번을 참고해주세요! #추천템 #가성비")
        String description
) {
}