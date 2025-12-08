package com.java.bukae.video.dto;

import com.java.bukae.video.entity.Video;

import java.time.LocalDateTime;
import java.util.UUID;

public record VideoResponse(
        UUID id,
        String title,
        String url,
        LocalDateTime createdAt
) {
    // Entity -> DTO 변환 메서드
    public static VideoResponse from(Video video) {
        return new VideoResponse(
                video.getId(),
                video.getTitle(),
                video.getUrl(),
                video.getCreatedAt()
        );
    }
}