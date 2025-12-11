package com.java.bukae.video.dto;

import com.java.bukae.video.entity.SocialPlatform;
import com.java.bukae.video.entity.VideoPost;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "업로드된 플랫폼 정보")
public record VideoPostResponse(
        @Schema(description = "플랫폼 종류 (YOUTUBE, TIKTOK, INSTAGRAM 등)")
        SocialPlatform platform,

        @Schema(description = "게시물 URL")
        String postUrl
) {
    public static VideoPostResponse from(VideoPost post) {
        return new VideoPostResponse(
                post.getPlatform(),
                post.getPostUrl()
        );
    }
}