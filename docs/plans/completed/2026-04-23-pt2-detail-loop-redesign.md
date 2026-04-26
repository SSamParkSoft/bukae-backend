# PT2 Detail Loop Redesign

Status: completed

## 목표

PT2를 heavy planning runtime에서 분리하고, `detail interview loop`로 재정의한다.

핵심 원칙:

- PT1은 canonical field 수집 단계다.
- PT2는 field의 디테일 부족분만 채우는 대화 단계다.
- heavy planning은 최종 생성 직전 1회만 실행한다.

## 구현 체크리스트

- [x] `planning_workspace_entered`를 heavy planning 시작이 아니라 PT2 진입 기록으로 해석한다.
- [x] 프론트는 PT2에서 질문 1개만 assistant bubble로 보여준다.
- [x] 프론트는 PT2 답변을 `planning/messages`로 보내되 heavy planning 즉시 재실행을 기대하지 않는다.
- [x] 프론트는 pt.1/pt.2가 충분하면 `finalize_planning`으로 최종 생성을 요청한다.
- [x] backend projection은 PT2용 `detail_gap_state`와 `next_question` surface를 읽을 수 있어야 한다.
- [x] backend/ai 계약 문서에서 `planning_workspace_entered -> heavy planning 시작` 표현을 제거한다.
- [x] final generation 진입 시점에만 heavy planning 1회 실행되도록 계약을 갱신한다.
- [x] PT2 대기 화면과 transcript가 새 계약과 맞는지 점검한다.

## 금지 규칙

- PT2 중간 턴마다 blueprint / critic / repair를 실행하지 않는다.
- PT2에서 candidate angles를 다시 생성하지 않는다.
- PT2를 브리프 승인 단계와 섞지 않는다.

## 현재 결정

- 상품홍보 MVP에서는 PT1 canonical 8개를 기준으로 한다.
- PT1만으로 충분하면 PT2를 스킵한다.
- PT2는 질문 품질보다 heavy planning 호출 억제가 우선이다.
