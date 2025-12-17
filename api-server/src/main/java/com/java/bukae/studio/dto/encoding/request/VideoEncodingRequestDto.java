package com.java.bukae.studio.dto.encoding.request;

import com.java.bukae.studio.dto.encoding.audio.AudioSettingsDto;
import com.java.bukae.studio.dto.encoding.config.MetadataDto;
import com.java.bukae.studio.dto.encoding.config.RenderSettingsDto;
import com.java.bukae.studio.dto.encoding.scene.SceneDto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;

import java.util.List;
import java.util.UUID;

@Builder(toBuilder = true)
@Schema(description = "영상 렌더링 요청 최상위 DTO (Worker 전송 페이로드)")
public record VideoEncodingRequestDto(

        @NotNull
        @Schema(description = "작업 ID (DB PK) - Worker 상태 업데이트용", example = "550e8400-e29b-41d4-a716-446655440000")
        UUID videoId,

        @NotNull
        @Schema(description = "영상 제목", example = "3단 우산 리뷰 영상")
        String videoTitle,

        @Schema(description = "영상 상세 설명", example = "가성비 좋은 우산 리뷰입니다.")
        String description,

        @Schema(description = "영상 생성 순번 (사전 채번된 번호)", example = "5")
        Long sequence,

        @Valid
        @NotNull
        @Schema(description = "렌더링 전역 설정 (해상도, FPS, 포맷 등)")
        RenderSettingsDto renderSettings,

        @Valid
        @NotNull
        @Schema(description = "오디오 전역 설정 (BGM, TTS 볼륨)")
        AudioSettingsDto audio,

        @Valid
        @NotEmpty
        @Schema(description = "씬(Scene) 목록 - 영상의 구성 순서")
        List<SceneDto> scenes,

        @Valid
        @NotNull
        @Schema(description = "영상 메타데이터 (원본 링크, 플랫폼 정보)")
        MetadataDto metadata
) {}