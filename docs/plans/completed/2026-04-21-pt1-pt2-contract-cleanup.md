# PT1/PT2 Contract Cleanup

Status: completed
Started: 2026-04-21
Completed: 2026-04-24
Owner: bukae-backend

## 목적

PT1/PT2가 아직 초기 개발 단계인 점을 활용해 legacy marker를 끌고 가지 않고, 기획 단계 전환 계약을 명확하게 정리한다.

## 1차 범위

- [x] PT2 진입 message type을 `planning_workspace_entered`로 통일한다.
- [x] `workspace_entered` 신규 사용을 제거한다.
- [x] `pt1_complete` 신규 사용을 제거한다.
- [x] PT2 진입 payload에서 `transition_type=pt1_complete`를 제거한다.
- [x] transcript hidden/control message 목록을 새 타입 기준으로 정리한다.
- [x] agent-test UI smoke fixture를 새 계약으로 갱신한다.
- [x] backend docs/generated docs를 새 계약으로 갱신한다.

## 2차 범위

- [x] `shootPlanned`를 UI helper로 격리하고 backend/AI normalized payload 판단에서 제거한다.
- [x] `shootEnvironment`를 촬영 조건의 단일 canonical input으로 고정한다.
- [x] `shoot_planned` AI fact sheet 의존을 제거한다.
- [x] frontend UI toggle은 저장되는 UI helper로 유지하고, AI 품질 판단의 canonical 제약은 `shootEnvironment`로 고정한다.

## 검증

- `python3 scripts/check_agent_docs.py`
- `python3 scripts/check_agent_docs.py` 통과
- AI PT2 target tests 통과
