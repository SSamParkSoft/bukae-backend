package com.java.bukae.youtube.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigInteger;

@Schema(description = "유튜브 영상 통계 정보 DTO")
public record YouTubeStatsResponse(

        @Schema(description = "조회수", example = "15420")
        BigInteger viewCount,

        @Schema(description = "좋아요 수", example = "1205")
        BigInteger likeCount,

        @Schema(description = "댓글 수", example = "340")
        BigInteger commentCount
) {}