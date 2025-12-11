package com.java.bukae.studio.dto.encoding.request;

import com.java.bukae.studio.dto.encoding.audio.AudioSettingsDto;
import com.java.bukae.studio.dto.encoding.config.MetadataDto;
import com.java.bukae.studio.dto.encoding.config.RenderSettingsDto;
import com.java.bukae.studio.dto.encoding.scene.SceneDto;
import lombok.Builder;

import java.util.List;

// [Worker 전송용] 영상 렌더링 요청 최상위 DTO
@Builder(toBuilder = true)
public record VideoEncodingRequestDto(
        // 작업 ID (DB의 PK) - Worker가 상태 업데이트 시 사용
        String videoId,

        // 영상 제목
        String videoTitle,

        // 영상 상세 설명
        String description,

        // 렌더링 전역 설정 (해상도, FPS 등)
        RenderSettingsDto renderSettings,

        // 오디오 전역 설정 (BGM, Voice 볼륨)
        AudioSettingsDto audio,

        // 씬(Scene) 목록 - 영상 순서 결정
        List<SceneDto> scenes,

        // 메타 데이터 (생성일시, 플랫폼 등)
        MetadataDto metadata
) {}