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
3. reference / category / intake 제출
  - 고정 입력과 라우팅 키를 저장한다.
4. planning 메시지 주고받기
  - 인터뷰 응답과 기획 방향 재제안 요청을 signal로 전달한다.
5. brief 승인 또는 revision
  - 승인 가능한 기획안 버전을 읽기 모델로 노출한다.
6. generation 요청 / 조회
  - 산출물 생성 시작과 결과 조회를 담당한다.
7. generation feedback 기반 재기획
  - 산출물 피드백이 다시 planning revision으로 돌아가도록 연결한다.

## backend 책임

- 단계별 write model과 project status를 유지한다.
- workflow signal을 올바른 시점에 보낸다.
- 결과와 failure를 projection/API로 노출한다.
