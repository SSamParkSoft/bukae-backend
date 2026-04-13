# Agent Harness Rollout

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
