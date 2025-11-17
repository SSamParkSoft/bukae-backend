package com.java.bookae.studio.entity;

public enum StudioJobStatus {
    PENDING,        // 작업 대기 중
    PROCESSING,     // 작업 처리 중 (세부 단계는 progressDetail 필드에 기록)
    COMPLETED,      // 작업 완료
    FAILED          // 작업 실패
}
