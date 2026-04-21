# Project Runtime Validation Sweep

## 날짜

- 2026-04-10

## 목적

- `bukae-backend`의 project runtime, DTO surface, agent-test QA 콘솔이 현재 `main` 기준에서 깨지지 않았는지 확인한다.
- `bukae-ai`와 맞물리는 workflow signal / persistence activity / response DTO 계약이 문서와 구현 기준으로 어긋나지 않는지 점검한다.

## 실행 항목

1. `python3 scripts/check_agent_docs.py`
2. `cd api-server && ./gradlew test`
3. `ProjectWorkflowSignals`와 AI workflow signal 문서 비교
4. `ProjectRuntimeInternalService`, DTO, agent-test runtime 흐름 점검

## 결과

- agent 문서 검사 통과
- Gradle 전체 테스트 통과
- `scripts/check_project_contracts.py`를 추가하고 `check_agent_docs.py`에 연결해 DTO / signal / agent-test runtime drift를 자동 점검하도록 정리
- `ProjectWorkflowSignals` 상수와 AI 문서의 signal 목록이 일치함
- persistence activity 이름 `fetchPlanningContext`, `persistPlanningResult`, `fetchGenerationContext`, `persistGenerationResult`, `recordProjectFailure` 가 AI 문서 기준과 일치함
- `agent-test` 정적 UI는 hub -> url -> analysis -> intake -> chat -> guide 흐름으로 연결돼 있으며, 계획 문서가 요구한 핵심 API 경로를 실제 runtime이 호출하고 있음
- analysis 요약 handoff, revise slot surface, generation revision focus, `briefRevisionNote` 자동 연결 같은 핵심 UX 신호가 runtime / modern-ui 코드에 남아 있는지 자동 점검 기준을 추가함
- `ProjectAgentTestJourneyControllerTest`를 추가해 happy path, revise loop, failure surface가 controller 레벨 API 여정으로 끊기지 않는지 검증함
- planning refresh는 별도 signal이 아니라 `/planning/refresh-options` 요청을 planning message 흐름으로 연결하는 기준이 유지됨

## 이번 점검에서 확인한 기준

- project signal 기준
  - `submitBenchmark`
  - `submitReferenceSelection`
  - `selectCategory`
  - `submitIntake`
  - `submitPlanningMessage`
  - `approveBrief`
  - `requestBriefRevision`
  - `requestGeneration`
- agent-test 주요 API 기준
  - `/projects/{projectId}/benchmark-analysis`
  - `/projects/{projectId}/reference-selection`
  - `/projects/{projectId}/planning/messages`
  - `/projects/{projectId}/planning/refresh-options`
  - `/projects/{projectId}/briefs`
  - `/projects/{projectId}/generations`

## 당시 남은 다음 작업

아래 항목은 2026-04-10 점검 당시 후속으로 남아 있던 내용이다. 현재는 harness smoke / journey / contract 검증 문서와 completed plan들로 대부분 흡수됐다.

1. failure surface와 버튼/이동 UX를 시나리오 단위로 검증한다.
2. 브라우저 기반 handoff 스모크 테스트를 자동화한다.
3. static page 허브와 API 여정의 연결 상태를 브라우저 기준으로 검증한다.
