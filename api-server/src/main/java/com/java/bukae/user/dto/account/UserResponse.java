package com.java.bukae.user.dto.account;

import com.java.bukae.user.entity.account.User;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Builder
@Schema(description = "사용자 프로필 정보 응답 DTO")
public record UserResponse(
                @Schema(description = "사용자 고유 ID", example = "550e8400...") UUID id,

                @Schema(description = "이메일", example = "user@example.com") String email,

                @Schema(description = "닉네임", example = "부캐마스터") String name,

                @Schema(description = "프로필 이미지 URL") String profileImageUrl,

                @Schema(description = "로그인 제공자", example = "kakao") String provider,

                @Schema(description = "사용자 권한 목록") Set<String> roles) {
        public static UserResponse from(User user) {
                return UserResponse.builder()
                                .id(user.getId())
                                .email(user.getEmail())
                                .name(user.getName())
                                .profileImageUrl(user.getProfileImageUrl())
                                .provider(user.getProvider())
                                .roles(user.getRoles() != null
                                                ? user.getRoles().stream().map(Enum::name).collect(Collectors.toSet())
                                                : Collections.emptySet())
                                .build();
        }
}