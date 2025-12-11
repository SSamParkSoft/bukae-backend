package com.java.bukae.video.dto;

import com.java.bukae.product.entity.ShoppingMall;
import com.java.bukae.video.entity.Video;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Schema(description = "비디오 상세 정보 응답")
public record VideoResponse(
        @Schema(description = "Video ID")
        UUID id,

        @Schema(description = "유저 ID")
        UUID userId,

        @Schema(description = "영상 제목")
        String title,

        @Schema(description = "영상 설명")
        String description,

        @Schema(description = "원본 영상 파일 주소 (Supabase/S3)")
        String fileUrl,

        @Schema(description = "수익화 파트너스 링크")
        String partnersLink,

        @Schema(description = "쇼핑몰 종류 (COUPANG 등)")
        ShoppingMall shoppingMall,

        // [수정] 단일 youtubeUrl 삭제 -> 업로드된 플랫폼 리스트로 변경
        @Schema(description = "업로드된 플랫폼 목록 (유튜브, 틱톡 등)")
        List<VideoPostResponse> posts,

        @Schema(description = "유저의 N번째 작품 (순번)")
        Long sequence,

        @Schema(description = "생성 일시")
        LocalDateTime createdAt
) {
    // Entity -> DTO 변환 메서드
    public static VideoResponse from(Video video) {
        return new VideoResponse(
                video.getId(),
                video.getUserId(),
                video.getTitle(),
                video.getDescription(),
                video.getFileUrl(),
                video.getPartnersLink(),
                video.getShoppingMall(),

                // [핵심] VideoPost 엔티티 리스트를 DTO 리스트로 변환
                // null 체크를 하여 안전하게 변환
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