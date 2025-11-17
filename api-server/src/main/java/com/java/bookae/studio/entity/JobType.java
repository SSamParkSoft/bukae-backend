package com.java.bookae.studio.entity;

public enum JobType {
    /**
     * 사용자가 직접 업로드한 영상을 AI가 분석하고 재편집하는 작업
     */
    AUTO_EDIT_UPLOADED_VIDEO,

    /**
     * 이미지, 텍스트 등 제공된 데이터를 기반으로 영상을 자동 생성하는 작업
     */
    AUTO_CREATE_VIDEO_FROM_DATA
}
