# AGENTS

이 파일은 `bukae-backend`에서 에이전트가 작업을 시작할 때 읽는 짧은 맵이다.

## 저장소 역할

- `api-server`: Spring API, Temporal gateway, persistence activity worker, projection, agent-test 정적 UI
- `worker`: 별도 worker 스크립트와 지원 도구

## project 경계에서 먼저 볼 파일

- `ARCHITECTURE.md`
- `docs/index.md`
- `docs/references/harness-engineering.md`
- `AGENT_TEST_PRODUCTION_PLAN.md`
- `api-server/src/main/java/com/java/bukae/project/workflow/TemporalWorkflowGatewayImpl.java`
- `api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`

## 작업 기본 규칙

- project 단계 전이 의미가 바뀌면 `docs/architecture/workflow-lifecycle.md`를 함께 갱신한다.
- AI contract가 바뀌면 `docs/architecture/ai-backend-contracts.md`와 `docs/generated/workflow-signals.md`를 함께 갱신한다.
- agent-test UI 흐름을 바꾸면 `docs/architecture/agent-test-runtime.md`와 `docs/product/*.md`를 함께 갱신한다.
- agent-test 사용자 여정이 바뀌면 `docs/generated/agent-test-scenarios.yaml`을 함께 갱신한다.
- `../bukae_client` 프론트 코드는 담당자 승인 없이는 수정하지 않는다. Spring/API 수정 중 프론트 반영이 필요하면 필요한 응답 필드, mapper 변경점, 호환성 주의사항을 문서나 보고서로 넘기고 실제 코드는 수정하지 않는다.

## 최소 검증

- `python3 scripts/check_agent_docs.py`
- `cd api-server && ./gradlew test`
