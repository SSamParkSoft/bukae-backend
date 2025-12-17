package com.java.bukae.video.dto;

import com.java.bukae.studio.entity.PlatformType;
import com.java.bukae.video.entity.Video;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Schema(description = "비디오 상세 정보 응답 DTO")
public record VideoResponse(
        @Schema(description = "Video ID (UUID)", example = "550e8400-e29b-41d4-a716-446655440000")
        UUID id,

        @Schema(description = "소유자 User ID", example = "00000000-0000-0000-0000-000000000000")
        UUID userId,

        @Schema(description = "영상 제목", example = "3단 접이식 우산 리뷰! #shorts")
        String title,

        @Schema(description = "영상 설명", example = "자세한 정보는 프로필 링크 1번을 참고해주세요.")
        String description,

        @Schema(description = "완성된 영상 파일 URL (Supabase CDN)", example = "https://your-project.supabase.co/storage/v1/object/public/videos/result_123.mp4")
        String fileUrl,

        @Schema(description = "수익화 파트너스 링크 (딥링크)", example = "https://link.coupang.com/a/bCdeF")
        String partnersLink,

        @Schema(description = "상품 출처 플랫폼", example = "COUPANG")
        PlatformType platformType,

        @Schema(description = "소셜 미디어 업로드 내역 목록")
        List<VideoPostResponse> posts,

        @Schema(description = "유저의 N번째 작품 (순번)", example = "1")
        Long sequence,

        @Schema(description = "생성 일시", example = "2025-12-14T15:30:00")
        LocalDateTime createdAt
) {
    public static VideoResponse from(Video video) {
        return new VideoResponse(
                video.getId(),
                video.getUserId(),
                video.getTitle(),
                video.getDescription(),
                video.getFileUrl(),
                video.getPartnersLink(),
                video.getPlatformType(),
                (video.getPosts() != null)
                        ? video.getPosts().stream()
                        .map(VideoPostResponse::from)
                        .collect(Collectors.toList())
                        : Collections.emptyList(),
                video.getSequence(),
                video.getCreatedAt()
        );
    }
}