# Agent Harness Rollout

Status: completed
Completed at: 2026-04-21

## 완료 요약

- project runtime과 agent-test UX를 리포지터리 내부 문서/스크립트/스모크 테스트 기준으로 탐색 가능하게 정리했다.
- `check_agent_docs.py`, `check_project_contracts.py`, static UI smoke test가 현재 계약과 하네스 표면을 검증한다.
- 남은 운영성 보강은 별도 active plan이 아니라 기능 개발 중 필요한 시점에 새 계획으로 분리한다.

## 목표

- 에이전트가 `bukae-backend`의 project runtime과 agent-test UX를 리포지터리 내부 정보만으로 다룰 수 있게 한다.
- project API, failure surface, agent-test 시나리오를 기록 시스템으로 고정한다.

## 현재 완료

- `AGENTS.md`, `ARCHITECTURE.md`, `docs/` 기본 체계 생성
- agent-test 시나리오 문서화
- 문서 존재와 기본 링크를 확인하는 체크 스크립트 추가
- project DTO / signal / agent-test runtime drift를 잡는 `scripts/check_project_contracts.py` 추가
- controller 레벨 `agent-test` happy path / revise loop / failure surface 시나리오 테스트 추가

## 다음 작업

1. failure surface와 버튼/이동 UX를 시나리오 단위로 검증
2. 브라우저 기반 handoff 스모크 테스트를 자동화할 최소 harness를 추가
3. static page 허브와 API 여정의 연결 상태를 브라우저 기준으로 검증
