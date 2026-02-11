package com.java.bukae.studio.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * [스튜디오 작업 상태]
 * <p>
 * 영상 생성 작업의 현재 단계 정의 및 상태 성격(종료 여부 등)을 판단합니다.
 * </p>
 */
@Getter
@RequiredArgsConstructor
public enum StudioJobStatus {

    PENDING("작업 대기 중"),
    PROCESSING("작업 처리 중"),
    COMPLETED("작업 완료"),
    FAILED("작업 실패"),
    CANCELLED("작업 취소");

    private final String description;

    /**
     * 작업의 '최종 종료 상태' 여부를 판단합니다.
     * 완료(COMPLETED), 실패(FAILED), 또는 취소(CANCELLED) 상태인 경우 true를 반환하여
     * 이후 불필요한 상태 변경(중복 업데이트 등)을 방지하는 가드로 사용됩니다.
     */
    public boolean isTerminalState() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }

    /**
     * 작업이 현재 진행 중(진행 가능)인 상태인지 확인합니다.
     */
    public boolean isInProgress() {
        return this == PENDING || this == PROCESSING;
    }
}