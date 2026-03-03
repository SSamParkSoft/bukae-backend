package com.java.bukae.agent.entity;

/**
 * [에이전트 작업 상태 정의]
 * <p>
 * 비동기 파이프라인에서 에이전트 작업(소싱, 분석, 인터뷰 대기, 생성 등)의 현재 상태를 나타냅니다.
 * </p>
 */
public enum JobStatus {
    PENDING, // 최초 생성 대기
    SOURCING, // 영상 및 정보 소싱 중
    ANALYZING, // 13대 지표 분석 중 (비전, 오디오, 텍스트)
    WAITING_USER_INTERVIEW, // 분석 완료 후 에이전트가 유저의 추가 입력을 기다림
    GENERATING, // 유저 인터뷰 결과를 반영하여 최종 대본 및 가이드 생성 중
    COMPLETED, // 처리 완료 (성공)
    FAILED // 처리 중 예외 발생 (실패)
}
