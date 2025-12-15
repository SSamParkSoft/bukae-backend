package com.java.bukae.video.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 영상이 업로드될 소셜 미디어 채널 (Target)
 */
@Getter
@RequiredArgsConstructor
public enum SocialChannel {

    YOUTUBE("YOUTUBE", "유튜브 쇼츠"),
    INSTAGRAM("INSTAGRAM", "인스타그램 릴스"),
    FACEBOOK("FACEBOOK", "페이스북 릴스");

    private final String code;
    private final String title;
}