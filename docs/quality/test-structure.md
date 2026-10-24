# Test Structure

## 목적

- backend Java 테스트, AI worker 테스트, UI smoke 테스트의 역할을 분리한다.
- contract 변경 시 반드시 돌릴 최소 검증 세트를 고정한다.

## Java 테스트 분류

### PR CI 선별 실행

- `scripts/run_api_ci.py`가 PR base/head의 merge-base부터 전체 변경을 확인한다. CI checkout은 PR merge 결과를 유지한다.
- 감사된 전용 경계(ideation, reference/common workflow, ReferenceIdeation/ReferenceIntelligence controller, 지정된 분석 서비스와 CommonReferenceAnalysis entity, ideation public/internal bundle) 및 project의 `*Test.java`만 변경되면 `com.java.bukae.project.*` 테스트를 실행한다. 일반분석·기획·이력·워크플로·project PostgreSQL 회귀를 유지한다. project 제품 코드 전체를 허용하지 않는다.
- MCP 범위는 `MCP_FILES`의 명시 파일만 허용한다. config에 있는 `McpConfigTest`/`McpSecurityIntegrationTest`, project 아래 `McpProtocolTest`·`ReferenceReadToolsTest`, MCP principal 테스트도 포함한다. 조회 adapter 2개와 `McpReadToolSupport`는 명시 inventory로 관리하며 미분류 MCP 쓰기 도구는 자동 허용하지 않는다. persistence-free 범위는 `test`만 실행하고 `postgresTest`를 계획적으로 생략한다. DB 경계는 `MCP_POSTGRES_FILES`로 구분하며 기존 `postgresTest`에서 해당 PostgreSQL 테스트를 실행한다. 아직 감사되지 않은 신규 파일은 전체 실행이다. OAuth request policy의 authorization-store 조회, client provisioner의 JDBC 저장, 연결 entity/repository/service 및 grant provider 변경은 DB 범위다. `McpGrantLifecyclePostgresTest`의 실제 SAS endpoint/rotation/revoke 검증과 credential round-trip을 함께 실행한다. 같은 클래스의 순수 unit 테스트 파일만 바꿀 때는 일반 MCP 범위를 사용한다. Resource security config/converter와 연결 관리 controller/DTO는 DB 범위에 포함한다.
- M3의 순수 `McpReadLimits`·`McpRequestLimitFilter`는 명시 MCP inventory다. `ReferenceReadToolsTest`에서 사용자별 bucket 공유·4개 callback 동시성·예외 permit 반환을, `McpRequestLimitFilterTest`에서 웹 경로 제외·원격 IP 경계를, `McpPreauthenticationLimitIntegrationTest`에서 실제 Servlet의 인증 전 429를 검증한다. 필터 등록을 소유한 `McpResourceSecurityConfig`는 기존 MCP DB 범위를 유지한다. 배포 workflow/helper와 CI 선택기 변경은 전체 gate를 선택한다.
- 기존 `CreateReferenceAnalysisRequest`, `ReferenceIdeationResponse`와 public fixture 변경은 project 회귀에 포함된 `McpProtocolTest`로 MCP 소비 계약도 검증한다. 조회 어댑터는 기존 service를 사용한다. `ReferenceReadToolsTest`는 입력·scope·공개 projection·길이 제한을, `McpResourceSecurityIntegrationTest`는 실제 인증 Servlet의 4종 조회 호출을 검증한다. project 변경에는 config에 있는 이 통합 테스트를 추가하며 MCP 변경에는 기존 `ReferenceIntelligenceServiceTest`, `ReferenceIdeationServiceTest`, `ReferenceAnalysisResponseV2Test`를 포함한다. 기존 service 테스트 파일 자체의 수정은 더 넓은 project 범위를 유지한다.
- MCP browser flow/filter/consent/응답 handler, 전용 browser config 및 consent template은 `mcp-browser` 범위다. 이 경계는 session/DB와 기존 Google callback을 함께 사용하므로 MCP 일반·PostgreSQL 테스트에 기존 Google 성공/실패 handler와 OAuth cookie repository 테스트를 추가한다. 해당 Google 공유 파일 자체를 바꾸면 전체 실행한다. browser 범위가 섞이면 MCP DB 범위를 포함하며 같은 class를 중복 추가하지 않는다.
- MCP 만료 정리 service/scheduler 변경은 DB 범위에 포함한다. scheduler의 실행 등록·OFF 조건은 일반 테스트, 7일 갱신·최초 연결 제한 제거·활성 replay 근거 보존·만료 credential 정리와 동시성은 기존 `McpGrantLifecyclePostgresTest`에서 검증한다. SQL·저장 구성 변경은 기존 보수적 전체 실행 규칙을 유지한다.
- project와 MCP가 함께 변경되면 필터 합집합을 사용한다. project wildcard에 포함된 `McpProtocolTest`를 별도 필터로 중복 추가하지 않는다. 한 번의 Gradle 호출로 `test [--tests ...] [postgresTest --tests ...] bootJar`를 실행하며 JUnit `postgres` tag 분리는 유지한다. 별도 MCP 테스트 task는 없다.
- 필터 no-match 실패를 끄지 않는다. 예상 class의 소스가 없으면 실행 전에 실패하며, 실행 후 XML에 예상 class의 테스트가 하나도 없으면 실패한다. 소스 컴파일과 bootJar도 유지한다.
- 공용 보안 chain, Google 로그인, user 공용 코드, SQL, 전역 설정, BOM/의존성, 빌드/CI/선택기, 미분류 경로, diff 실패, 빈 변경은 전체 테스트다. `security/**`와 `user/**` 전체를 허용하지 않는다. rename은 삭제/추가 양쪽 경로를 검사한다. docs의 Markdown만 선별 판단에서 제외하며 docs-only도 이 실행기를 호출하면 전체 실행한다.
- 로그와 `GITHUB_STEP_SUMMARY`에 범위·이유·필터 명령·실제 보고 class/테스트 수·Gradle 전체 시간 및 task별 시간/결과를 남긴다. XML 시간은 테스트 실행 시간이며 캐시 결과일 수 있다. compile·일반 테스트·PostgreSQL·bootJar 시간은 같은 Gradle 호출의 임시 관측 hook에서 수집한다. 변경 감지·runner 준비 시간은 Actions step 시간과 함께 비교한다.
- GitHub Actions 수동 실행(`workflow_dispatch`)은 PR SHA가 없으므로 전체 테스트다. 로컬 강제 전체: `python3 scripts/run_api_ci.py --full`; 선택만 확인: `CI_BASE_SHA=<base SHA> CI_HEAD_SHA=<head SHA> python3 scripts/run_api_ci.py --dry-run`.
- 선택기 검증: `python3 scripts/test_run_api_ci.py` (Java/Docker 불필요). 선택기를 바꾸는 PR 자체와 M1 최초 도입 PR은 공용 인증/BOM/SQL 변경 때문에 전체 실행이다. 이후 감사된 MCP 전용 변경은 좁은 범위를 사용한다. 테스트 삭제나 no-match 무시로 시간을 줄이지 않으며 동일 runner/cache 조건에서 실제 제외 범위와 시간을 함께 확인한다.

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
