package com.java.bukae.studio.entity;

public enum JobType {
    /**
     * 이미지, 텍스트 등 제공된 데이터를 기반으로 영상을 자동 생성하는 작업
     */
    AUTO_CREATE_VIDEO_FROM_DATA,
    /**
     * 사용자가 직접 촬영한 영상을 기반으로 생성하는 작업
     */
    USER_EDIT_VIDEO // 사용자가 직접 편집한 영상 생성
}
