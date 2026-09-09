# Test Structure

## 목적

- backend Java 테스트, AI worker 테스트, UI smoke 테스트의 역할을 분리한다.
- contract 변경 시 반드시 돌릴 최소 검증 세트를 고정한다.

## Java 테스트 분류

### PR CI 선별 실행

- `scripts/run_api_ci.py`가 PR base/head의 merge-base부터 전체 변경을 확인한다. CI checkout은 PR merge 결과를 유지한다.
- 감사된 전용 경계(ideation, reference/common workflow, ReferenceIdeation/ReferenceIntelligence controller, 지정된 분석 서비스와 CommonReferenceAnalysis entity, ideation public/internal bundle) 및 project의 `*Test.java`만 변경되면 `com.java.bukae.project.*` 테스트를 실행한다. 정확한 allowlist는 스크립트가 기준이다.
- 일반분석·기획·이력·워크플로·project PostgreSQL 회귀를 함께 포함한다. project 패키지 전체 제품 코드를 선별 대상으로 간주하지 않는다.
- 공용 코드, SQL, 설정, 의존성, 빌드/CI/선택기, 미분류 경로, diff 실패, 빈 변경은 전체 테스트로 돌아간다. rename은 삭제/추가 양쪽 경로를 검사한다. docs의 Markdown만 선별 판단에서 제외하며 docs-only도 이 실행기를 호출하면 전체 실행한다.
- 한 번의 Gradle 호출로 `test [--tests ...] postgresTest [--tests ...] bootJar`를 실행한다. 필터가 맞는 테스트를 못 찾으면 Gradle 기본 실패를 유지한다. 테스트 소스 컴파일·Spring/컨테이너 기동·bootJar는 여전히 필요하다.
- 로그에 선택 범위·이유·명령을 출력한다. GitHub Actions 수동 실행(`workflow_dispatch`)은 PR SHA가 없으므로 전체 테스트다. 로컬 강제 전체: `python3 scripts/run_api_ci.py --full`; 선택만 확인: `CI_BASE_SHA=<base SHA> CI_HEAD_SHA=<head SHA> python3 scripts/run_api_ci.py --dry-run`.
- 선택기 검증: `python3 scripts/test_run_api_ci.py`. 테스트 삭제/캐시 추가 없음. 선택기를 도입·변경하는 PR 자체는 전체 실행이며 실제 시간 절감은 후속 전용 변경 PR에서 측정한다.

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
  - project happy path / revise loop / failure surface 검증

현재 `ProjectJourneyControllerTest`는 controller 테스트가 아니라 journey/integration 테스트로 분류한다.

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

## Static harness UI

- Spring `api-server/src/main/resources/static`에 있던 `agent-test*` 정적 QA 페이지는 제거됐다.
- 이 저장소는 더 이상 `tests/ui`, Playwright static server, `npm run ui:smoke`를 운영하지 않는다.
- 제품 화면 검증은 별도 프론트엔드 저장소의 테스트 세트에서 담당한다.

## 계약 변경 시 최소 테스트 세트

### Backend API / DTO / workflow contract 변경

```bash
python3 scripts/check_agent_docs.py
cd api-server
./gradlew test --tests com.java.bukae.project.controller.ProjectWorkflowControllerTest --tests com.java.bukae.project.controller.ProjectIntakeWorkflowControllerTest --tests com.java.bukae.project.controller.ProjectPlanningWorkflowControllerTest --tests com.java.bukae.project.integration.ProjectJourneyControllerTest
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
