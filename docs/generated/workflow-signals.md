# Workflow Signals

## 주요 signal

- benchmark 제출
- intake 제출
  - payload 주요 필드
    - `categoryCustom`
    - `faceExposurePlan`
    - `faceExposureCustom`
    - `targetDurationSec`
    - `shootEnvironment`
    - `coreMaterial`
- planning message 제출
  - `planning_workspace_entered`
  - `free_text`
  - `refresh_request`
  - `revision_note`
  - pt.1 질문 카드 응답
  - pt.2 대화 응답
  - `finalize_planning`
- brief 승인
- brief revision 요청
- generation 요청

## 사용자 경험 매핑

- benchmark 제출
  - URL 입력 및 멀티모달 분석 시작
- intake 제출
  - 기획 프리세팅 수집 완료
  - MVP에서는 heavy planning이 아니라 fast pt.1 질문 생성만 시작
- planning message 제출
  - `slot_answer`: pt.1 질문 카드 응답 저장 / 경량 병합
  - `planning_workspace_entered`: pt.2 진입 기록. heavy planning 시작 트리거가 아니다.
  - `free_text`, `revision_note`, `refresh_request`: pt.2 detail-gap 대화 응답, 기획 방향 재제안 요청
  - `finalize_planning`: pt.1/pt.2에서 수집한 정보를 바탕으로 승인 가능한 브리프와 generation blueprint를 만드는 heavy planning 트리거
- brief 승인 / revision
  - 기획안 확정 또는 보정
- generation 요청
  - 승인된 브리프 기준 guide/script artifact 생성 시작

`POST /planning/refresh-options`는 별도 workflow signal이 아니라 `refresh_request` 타입의 planning message로 변환되어 전달된다.

gateway 구현과 ai 저장소의 workflow spec을 함께 참고한다.
