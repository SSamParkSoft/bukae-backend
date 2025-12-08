package com.java.bukae.studio.dto.encoding.scene;

// 장면 전환 효과 설정
public record TransitionDto(
        // 효과 타입 ("fade", "slide", "zoom", "wipe", "rotate", "none")
        String type,

        // 전환 효과 지속 시간 (초 단위)
        double duration,

        // 방향 ("left", "right", "up", "down") - slide, wipe 효과용
        String direction,

        // 가속도 함수 ("linear", "easeIn", "easeOut", "easeInOut")
        String easing,

        // 확대 비율 (예: 1.5) - zoom 효과용
        Double scale,

        // 회전 각도 (예: 360) - rotate 효과용
        Integer angle
) {}