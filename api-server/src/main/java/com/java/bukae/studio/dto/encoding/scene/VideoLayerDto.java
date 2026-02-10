package com.java.bukae.studio.dto.encoding.scene;

import com.java.bukae.studio.dto.encoding.effect.MotionDto;
import com.java.bukae.studio.dto.encoding.style.TransformDto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "비디오 레이어 설정 (User Upload)")
public record VideoLayerDto(

                @NotBlank @Schema(description = "비디오 파일 URL (S3/CDN)", example = "https://cdn.supabase.co/videos/user_upload_01.mp4") String url,

                @Schema(description = "화면 맞춤 방식", example = "cover", allowableValues = {
                                "cover", "contain" }) String fit,

                @Schema(description = "영상 반복 재생 여부 (길이가 짧을 경우)", example = "true") boolean loop,

                @Schema(description = "[New] 원본 오디오 음소거 여부 (기본 true)", example = "true") boolean mute,

                @Schema(description = "트리밍 시작 지점 (초)", example = "0.0") double trimStart,

                @Schema(description = "트리밍 종료 지점 (초) - null이면 끝까지", example = "5.5") Double trimEnd,

                @Valid @Schema(description = "위치 및 크기 변환 정보") TransformDto transform,

                @Valid @Schema(description = "비디오 모션 효과") MotionDto motion) {
}
