package com.java.bukae.studio.dto.encoding.scene;

import com.java.bukae.studio.dto.encoding.audio.VoiceLayerDto;
import com.java.bukae.studio.dto.encoding.effect.EffectLayerDto;
import com.java.bukae.studio.dto.encoding.layer.ImageLayerDto;
import com.java.bukae.studio.dto.encoding.layer.TextOverlayDto;

// 영상의 한 장면(Scene) 정의
public record SceneDto(
        int sceneId,         // 씬 고유 ID
        int order,           // 재생 순서
        double duration,     // 씬 지속 시간 (초)
        TransitionDto transition, // 장면 전환 효과
        ImageLayerDto image,      // 배경 이미지
        TextOverlayDto text,      // 자막 텍스트
        VoiceLayerDto voice,      // 씬 전용 음성
        EffectLayerDto effects    // 특수 효과
) {}