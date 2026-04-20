# Test Structure

## 목적

- backend Java 테스트, AI worker 테스트, UI smoke 테스트의 역할을 분리한다.
- contract 변경 시 반드시 돌릴 최소 검증 세트를 고정한다.

## Java 테스트 분류

### Unit / slice 테스트

- 위치: `api-server/src/test/java/com/java/bukae/**/service`, `**/runtime`, `**/workflow`
- 목적:
  - service rule
  - projection update
  - DTO shaping
  - Temporal gateway fallback

### Controller slice 테스트

- 위치: `api-server/src/test/java/com/java/bukae/**/controller`
- 목적:
  - request validation
  - security slice
  - endpoint response shape
  - controller-service 연결

### Journey / integration 테스트

- 위치: `api-server/src/test/java/com/java/bukae/project/integration`
- 목적:
  - 여러 controller endpoint를 이어 호출했을 때 API sequence가 끊기지 않는지 검증
  - agent-test happy path / revise loop / failure surface 검증

현재 `ProjectAgentTestJourneyControllerTest`는 controller 테스트가 아니라 journey/integration 테스트로 분류한다.

## AI 테스트 분류

### Unit

- pure helper, schema, context builder, artifact builder
- 예: `test_generation_context.py`, `test_category_profiles.py`, `test_artifact_validation.py`

### Runtime

- benchmark/planning/generation runtime assembly
- 예: `test_benchmark_runtime.py`, `test_project_runtime_logic.py`, `test_generation_llm_engine.py`

### Contracts

- backend와 교환하는 payload, persistence payload, workflow signal shape
- 예: `test_project_persistence_payloads.py`, `test_agent_command_payload.py`, `test_agent_status_payload.py`

### Workflow

- Temporal workflow state, step policy, failure classification
- 예: `test_project_workflow_runtime.py`, `test_project_workflow_steps.py`, `test_project_workflow_policies.py`

### Prompt / LLM

- prompt budgeting, planning LLM pipeline, PT1 question generation
- 예: `test_prompt_budgeting.py`, `test_planning_llm_engine.py`, `test_pt1_question_engine.py`

## UI smoke 테스트 기준

- 위치: `tests/ui`
- 기준 정적 파일:
  - `/`
  - `agent-test.html`
  - `agent-test-url.html`
  - `agent-test-analysis.html`
  - `agent-test-intake.html`
  - `agent-test-chat.html`
  - `agent-test-guide.html`
- 실행:
  - `npm run ui:smoke`
- 범위:
  - desktop Chrome 기준 정적 렌더링 smoke
  - layout regression, 필수 텍스트/컨테이너 존재, JS runtime boot 확인
- 범위 밖:
  - backend API integration
  - Temporal workflow correctness
  - 모바일/태블릿 layout

## 계약 변경 시 최소 테스트 세트

### Backend API / DTO / workflow contract 변경

```bash
python3 scripts/check_agent_docs.py
cd api-server
./gradlew test --tests com.java.bukae.project.controller.ProjectWorkflowControllerTest --tests com.java.bukae.project.controller.ProjectIntakeWorkflowControllerTest --tests com.java.bukae.project.controller.ProjectPlanningWorkflowControllerTest --tests com.java.bukae.project.integration.ProjectAgentTestJourneyControllerTest
```

### Static harness UI 변경

```bash
npm run ui:smoke
python3 scripts/check_agent_docs.py
```

### AI worker planning / prompt / workflow contract 변경

```bash
cd ../bukae-ai
./venv/bin/python scripts/check_agent_docs.py
./venv/bin/python -m unittest tests.test_llm_client tests.test_prompt_budgeting tests.test_planning_llm_engine tests.test_pt1_question_engine tests.test_project_runtime_logic tests.test_project_workflow_runtime
```

## 현재 원칙

- controller 테스트는 단일 controller slice에 머무른다.
- journey 테스트는 `project/integration` 아래에 둔다.
- UI smoke는 하네스 정적 파일 기준 smoke이며 backend integration을 대체하지 않는다.
- contract drift는 `scripts/check_project_contracts.py`를 `check_agent_docs.py` 경유로 먼저 잡는다.
