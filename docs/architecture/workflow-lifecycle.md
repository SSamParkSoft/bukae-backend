# Workflow Lifecycle

## 사용자 경험 단계

1. URL 입력 및 멀티모달 분석
2. 고정 입력 수집
3. 대화형 기획 보조
4. 조건부 꼬리질문
5. 기획안 생성
6. 산출물 생성 및 검수

## backend 내부 해석

1. project 생성
  - 초기 엔티티와 projection을 만든다.
2. benchmark 제출 / 분석 조회
  - 레퍼런스 영상 분석 상태를 노출한다.
  - 동일 `normalizedSourceUrl`, 현재 `analysisVersion`, 7일 TTL 조건을 모두 만족하는 완료 benchmark 분석이 있으면 새 AI 분석 signal을 보내지 않고 기존 분석 payload를 project별 새 analysis row로 복제한다.
  - cache hit 시 project는 `BENCHMARK_ANALYZING`을 거치지 않고 `INTAKE_READY` / `INTAKE_FORM`으로 전이된다.
3. reference / category / intake 제출
  - 고정 입력과 라우팅 키를 저장한다.
4. pt.1 fast 질문 생성
  - intake 제출 후 heavy planning이 아니라 `PRODUCT_PROMOTION` fast 질문 surface를 먼저 노출한다.
5. planning 메시지 주고받기
  - `slot_answer`는 pt.1 답변 저장 / 경량 병합으로 처리한다.
  - `planning_workspace_entered`는 pt.2 화면 진입 기록으로 저장하고, 기존 pt.1 질문 surface를 비운 뒤 finalize-ready projection으로 정리한다.
  - `free_text`, `revision_note`, `refresh_request`는 pt.2 디테일 보강 요청으로 전달한다.
6. brief 승인 또는 revision
  - 충분한 정보가 모이면 heavy planning 1회 실행 후 승인 가능한 기획안 버전을 읽기 모델로 노출한다.
7. generation 요청 / 조회
  - 산출물 생성 시작과 결과 조회를 담당한다.
8. generation feedback 기반 재기획
  - 산출물 피드백이 다시 planning revision으로 돌아가도록 연결한다.

## backend 책임

- 단계별 write model과 project status를 유지한다.
- workflow signal을 올바른 시점에 보낸다.
- 결과와 failure를 projection/API로 노출한다.
