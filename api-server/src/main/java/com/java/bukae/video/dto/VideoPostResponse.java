package com.java.bukae.video.dto;

import com.java.bukae.video.entity.SocialChannel;
import com.java.bukae.video.entity.VideoPost;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "비디오 소셜 미디어 업로드 정보 DTO")
public record VideoPostResponse(
        @Schema(description = "업로드된 소셜 채널", example = "YOUTUBE")
        SocialChannel channel,

        @Schema(description = "해당 게시물 바로가기 URL", example = "https://youtube.com/shorts/AbCdEfGhIjK")
        String postUrl
) {
    public static VideoPostResponse from(VideoPost post) {
        return new VideoPostResponse(
                post.getChannel(),
                post.getPostUrl()
        );
    }
}