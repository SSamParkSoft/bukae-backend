package com.java.bukae.user.dto;

import com.java.bukae.user.entity.User;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.util.UUID;

@Data
@Builder
@Schema(description = "사용자 정보 조회 응답 DTO")
public class UserResponse {

    @Schema(description = "사용자 고유 ID (UUID)", example = "550e8400-e29b-41d4-a716-446655440000")
    private UUID id;

    @Schema(description = "사용자 이메일", example = "test@example.com")
    private String email;

    @Schema(description = "사용자 이름 (닉네임)", example = "김부캐")
    private String name;

    @Schema(description = "프로필 이미지 URL", example = "https://lh3.googleusercontent.com/a/ACg8oc...")
    private String profileImageUrl;

    public static UserResponse from(User user) {
        return UserResponse.builder()
                .id(user.getId())
                .email(user.getEmail())
                .name(user.getName())
                .profileImageUrl(user.getProfileImageUrl())
                .build();
    }
}