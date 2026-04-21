# PT1/PT2 Contract Cleanup

Status: active
Started: 2026-04-21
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
- [ ] frontend UI toggle을 draft-only 상태로 격리할지 결정한다.

## 검증

- `python3 scripts/check_agent_docs.py`
- `cd api-server && ./gradlew test`
- `npm run ui:smoke`
