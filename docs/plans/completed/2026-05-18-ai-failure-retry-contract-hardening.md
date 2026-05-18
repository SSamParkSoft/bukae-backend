# 2026-05-18 AI Failure Retry Contract Hardening Plan

## Status

- State: Implemented locally, awaiting deploy/GPU sync if approved
- Owner: backend / AI worker / frontend contract
- Scope:
  - Spring project failure surface
  - Temporal workflow failure lifecycle
  - `bukae-ai` failure classification and failure persistence payload
  - retryable LLM failure taxonomy
  - frontend polling and retry contract documentation
- Non-goal:
  - frontend source code 수정
  - 저품질 fallback으로 실패를 성공 처리
  - LLM validation 실패를 규칙 기반 보정으로 감추기
  - 외부 queue / Redis / 신규 인프라 추가

## Implementation Update - 2026-05-18

Implemented:

- `bukae-ai` failure source mapping now records `submitIntake` / `handle_intake_submission` PT1 failures as `source=planning`.
- `bukae-ai` LLM failure taxonomy now separates retryable PT1/generation contract failures from non-retryable missing prompt registration.
- retryable workflow failures are persisted and then kept alive instead of always failing the workflow run.
- Spring added `POST /api/v1/projects/{projectId}/planning/retry`.
- Spring generation retry now accepts `FAILED + GENERATION + retryable generation failure` and creates a new generation request.
- outbox max-attempt dead-letter now records a user-visible project failure for real dispatch failures.
- project failure idempotency no longer depends on volatile `occurredAt`.
- failure surface docs and frontend API contract docs now describe polling stop and retry action rules.

Verified:

- `bukae-ai`: `./venv/bin/python -m unittest tests.test_failure_classification tests.test_project_persistence_payloads tests.test_project_workflow_runtime tests.test_project_workflow_policies`
- `bukae-ai`: `./venv/bin/python -m unittest tests.test_llm_client tests.test_prompt_budgeting tests.test_benchmark_runtime tests.test_benchmark_engine_resolver tests.test_gemini_frontend_analysis_normalizer tests.test_planning_llm_engine tests.test_failure_classification tests.test_project_persistence_payloads tests.test_project_workflow_runtime tests.test_project_workflow_policies`
- `bukae-backend/api-server`: `./gradlew --no-daemon test --tests com.java.bukae.project.service.ProjectPlanningServiceTest --tests com.java.bukae.project.service.ProjectGenerationServiceTest --tests com.java.bukae.project.workflow.ProjectWorkflowOutboxServiceTest --tests com.java.bukae.project.runtime.ProjectRuntimeInternalServiceTest`
- `bukae-backend/api-server`: `./gradlew --no-daemon test`

## Executive Summary

현재 Bukae의 실패 전파 구조는 기본 방향이 맞다.

```text
bukae-ai Temporal activity 실패
→ failure classification
→ Spring recordProjectFailure persistence activity
→ project / project_view / planning_view / generation_view / benchmark_submission 실패 기록
→ frontend polling response의 failure surface로 표시
```

하지만 "프론트가 실패를 받고 다시 시도한다"는 제품 계약까지 보장하기에는 아직 결함이 있다.

핵심 문제는 네 가지다.

1. `submitIntake` 중 PT1 질문 생성 실패는 실제로 planning 실패인데 `source=intake`로 기록될 수 있다.
2. `ProjectWorkflow`가 실패 기록 후 예외를 다시 던져 workflow run이 실패 종료될 수 있다.
3. frontend retry 버튼이 호출할 stage별 재시도 계약이 명시적이지 않다.
4. LLM 실패가 transient failure, contract failure, user/input failure로 충분히 분리되어 있지 않다.

이 계획의 목표는 "프론트가 failure를 보고 retryable이면 재시도 버튼을 띄워도 실제로 성공할 수 있는 backend/workflow 계약"을 닫는 것이다.

## Target UX Contract

프론트의 표준 동작은 아래로 고정한다.

```text
1. 사용자가 stage action을 실행한다.
2. 프론트는 stage별 GET API를 polling한다.
3. 응답에 failure == null이면 계속 polling한다.
4. 응답에 failure != null이면 polling을 멈춘다.
5. failure.retryable == false이면 안내 메시지만 보여준다.
6. failure.retryable == true이면 다시 시도 버튼을 보여준다.
7. 다시 시도 버튼은 stage별 backend retry contract를 호출한다.
8. backend가 새 attempt를 accept하면 stale failure를 clear하고 다시 polling한다.
```

프론트는 LLM을 직접 재시도하지 않는다. 프론트는 사용자 action만 전달하고, 재시도 가능 여부와 상태 정리는 backend/workflow가 책임진다.

## Current State

### AI Worker

관련 파일:

- `bukae-ai/src/platform/workflows/project_workflow.py`
- `bukae-ai/src/platform/workflows/failure_classification.py`
- `bukae-ai/src/platform/workflows/persistence_payloads.py`
- `bukae-ai/src/platform/workflows/policies.py`

현재 동작:

- signal 처리 중 예외가 발생하면 `classify_project_failure(exc)`를 호출한다.
- `recordProjectFailure` persistence activity payload를 만든다.
- 실패 기록 activity를 호출한다.
- workflow log를 남긴 뒤 예외를 다시 던진다.

문제:

- 실패 기록 후 `raise`하기 때문에 workflow가 failed state로 닫힐 수 있다.
- `submitIntake`의 PT1 실패는 `signalName=submitIntake`, `operationName=handle_intake_submission`, `currentStep=PLANNING` 조합이다.
- `_source_from_signal()`은 `intake`를 `planning`보다 먼저 검사한다.
- 따라서 PT1 실패가 `source=intake`로 persistence될 수 있다.
- Spring `recordProjectFailure`는 `source=intake` 전용 branch가 없다.
- 결과적으로 `PlanningView`가 실패 상태로 업데이트되지 않을 수 있다.

### Spring Backend

관련 파일:

- `api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxService.java`
- `api-server/src/main/java/com/java/bukae/project/service/ProjectIntakeService.java`
- `api-server/src/main/java/com/java/bukae/project/service/ProjectPlanningService.java`
- `api-server/src/main/java/com/java/bukae/project/service/ProjectGenerationService.java`
- `api-server/src/main/java/com/java/bukae/project/dto/response/FailureSurfaceResponse.java`

현재 동작:

- `recordProjectFailure()`는 `source`에 따라 planning/generation/benchmark projection을 업데이트한다.
- 공통으로 `project.markFailed()`와 `projectView.updateFailure()`를 수행한다.
- planning source이면 `PlanningSession`, `PlanningView`를 FAILED로 만든다.
- generation source이면 `GenerationRequest`, `GenerationView`를 FAILED로 만든다.
- benchmark source이면 최신 `BenchmarkSubmission`을 FAILED로 만든다.
- `ProjectPlanningService`는 retryable planning failure일 때 planning API 접근을 일부 허용한다.
- `ProjectGenerationService.createGeneration()`은 새 generation request 생성 시 project/generation failure를 clear한다.

문제:

- `source=intake` 실패는 project/projectView만 실패 처리되고 stage projection은 약하다.
- `ProjectWorkflowOutboxService` dead-letter는 project failure로 전파되지 않는다.
- retryable failure가 있어도 workflow가 이미 닫혔으면 outbox signal dispatch가 실패할 수 있다.
- generation retry는 새 generation request 방식으로 자연스럽지만, failed project status에서 `assertGenerationEntryReady()`가 통과하지 못할 수 있다.
- planning PT1 실패는 사용자가 아직 질문에 답할 수 없는 단계라 `POST /planning/messages`로 재시도하기 애매하다.

### Product Docs

관련 문서:

- `docs/product/failure-surfaces.md`
- `docs/product/frontend-api-contract.md`
- `docs/architecture/ai-backend-contracts.md`
- `docs/architecture/workflow-lifecycle.md`

현재 문서 방향:

- `failure.retryable=true`이면 같은 단계에서 다시 시도 버튼 노출.
- `failure.retryable=false`이면 조치 메시지 노출.
- project detail, planning, generation 응답이 같은 failure surface를 공유.

부족한 점:

- retry 버튼이 호출할 endpoint가 stage별로 명확하지 않다.
- retry request가 stale failure를 언제 clear하는지 명시되어 있지 않다.
- workflow fail-close와 retry button의 충돌이 문서화되어 있지 않다.

## Failure Taxonomy

LLM 실패는 하나로 보지 않는다. 최소 아래 3종으로 나눈다.

### Transient LLM Failure

예:

- timeout
- rate limit
- quota exhausted but recoverable
- network/DNS/connectivity
- provider 5xx
- 일시적 structured JSON parse failure
- 모델이 필수 field를 누락했지만 같은 prompt로 재시도 가능성이 있는 경우

정책:

- `retryable=true`
- frontend retry 버튼 노출
- 내부 activity retry도 가능
- 반복 실패 시 max attempt 이후 failure surface 유지

### LLM Contract Failure

예:

- prompt/schema가 요구하는 필드가 코드 검증과 불일치
- generation guide duration contract가 계속 어긋남
- PT1 target slot 질문 누락이 prompt 계약상 반복됨
- response shape는 JSON이지만 product invariant를 만족하지 못함

정책:

- 기본은 `retryable=true`로 두되, 사용자에게 "잠시 후 다시 시도"가 아니라 "생성 조건을 다시 조정하거나 반복되면 문의" 메시지를 준다.
- 운영 관점에서는 prompt/schema 수정 대상이다.
- fallback success 금지.
- 재시도는 새 LLM attempt를 생성하되, 같은 실패가 일정 횟수 이상 반복되면 non-retryable로 격상할 수 있다.

### User/Input Failure

예:

- benchmark source가 너무 김
- 비공개/로그인 필요한 URL
- 카테고리와 payload 불일치
- 필수 사용자 입력 누락
- 권한/인증 문제

정책:

- `retryable=false`
- suggestedAction에 사용자가 고쳐야 하는 입력을 명확히 제공
- 같은 payload 자동 재시도 금지

## Target Backend Contract

### Common Failure Surface

모든 stage 조회 응답은 아래 의미를 유지한다.

```json
{
  "failure": {
    "stage": "PLANNING",
    "code": "planning_pt1_failed",
    "summary": "PT1 질문 생성 중 오류가 발생했습니다.",
    "retryable": true,
    "suggestedAction": "다시 시도해 주세요.",
    "source": "planning",
    "occurredAt": "2026-05-18T..."
  }
}
```

규칙:

- `failure == null`: 진행 중 또는 정상 완료
- `failure.retryable == true`: 같은 stage에서 retry CTA 가능
- `failure.retryable == false`: 안내만 표시
- `source`는 사용자가 위치한 화면과 일치해야 한다.
- PT1은 intake submit으로 시작돼도 source는 `planning`이다.
- generation failure는 특정 `generationRequestId`와 연결되어야 한다.

### Retry Acceptance

retry request가 backend에 도달하면 다음을 보장한다.

```text
1. 현재 failure가 retryable인지 확인한다.
2. stage가 요청 endpoint와 맞는지 확인한다.
3. 새 attempt row 또는 signal outbox를 만든다.
4. stale failure를 clear한다.
5. project status/currentStep을 해당 stage in-progress 또는 ready 상태로 되돌린다.
6. workflow가 signal을 받을 수 있는 상태인지 보장한다.
7. response는 pending 상태를 반환한다.
```

### Workflow Lifecycle

retryable product failure의 경우 workflow는 가능하면 살아 있어야 한다.

권장:

- AI activity 실패를 recordProjectFailure까지 성공적으로 저장한 경우, retryable failure는 workflow run을 즉시 fail-close하지 않는다.
- state에는 `last_failure_*`를 남기되 event loop는 계속 유지한다.
- 다음 signal은 `policies.py`의 current_step 기반 guard로 허용한다.

대안:

- workflow를 fail-close한다면 Spring retry endpoint가 새 workflow run을 시작하거나 signal-with-start를 사용해야 한다.
- 이 방식은 구현 복잡도가 크고 workflow id reuse policy, stale outbox, idempotency를 추가로 설계해야 한다.

MVP는 "retryable failure 후 workflow keep-alive"를 우선한다.

## Stage-Specific Contract

### Benchmark Retry

현재 action:

- benchmark URL 제출

권장 retry:

- 기존 benchmark submit endpoint를 재사용하거나 `POST /api/v1/projects/{projectId}/benchmark/retry`를 추가한다.

규칙:

- source가 `benchmark`이고 retryable이면 같은 URL로 재시도 가능.
- 너무 긴 영상, 로그인 필요, 권한 문제는 non-retryable.
- download/provider/rate-limit/timeout은 retryable.
- retry 시작 시 `ProjectView.clearFailure()`.
- 최신 `BenchmarkSubmission`은 새 row로 만들거나 기존 실패 row와 attempt linkage를 명확히 둔다.

### PT1 / Planning Initialization Retry

현재 action:

- `POST /api/v1/projects/{projectId}/intake`
- 이후 AI worker가 `handle_intake_submission`에서 PT1 질문을 생성한다.

문제:

- 사용자는 아직 planning 질문에 답할 수 없다.
- 따라서 `POST /planning/messages`는 PT1 재시도 endpoint로 부적절하다.

권장 retry:

- `POST /api/v1/projects/{projectId}/planning/retry`

규칙:

- `project.status=FAILED`, `currentStep=PLANNING`, `PlanningView.failureRetryable=true`일 때 허용.
- 최신 intake submission과 product fact sheet를 재사용한다.
- 새 planning session을 만들지 기존 session을 재사용할지 명확히 정한다.
  - MVP 권장: 기존 planning session이 있으면 FAILED에서 DRAFTING/WAITING 상태로 되돌리고 retry signal을 보낸다.
  - planning session이 없으면 새 planning session을 만든다.
- workflow signal은 `SUBMIT_INTAKE` 재사용 또는 별도 `RETRY_PLANNING` signal 중 하나를 택한다.
  - MVP 권장: payload가 이미 intake context에서 재구성 가능하면 `SUBMIT_INTAKE` 재사용.
  - 장기 권장: 별도 `RETRY_PLANNING` signal로 의도를 명확히 분리.

### PT2 / Planning Message Retry

현재 action:

- `POST /api/v1/projects/{projectId}/planning/messages`
- `POST /api/v1/projects/{projectId}/planning/refresh-options`

권장 retry:

- retryable planning failure이면 기존 planning message/refresh endpoint를 허용하되, docs에 명시한다.
- PT1 초기화 retry는 별도 `/planning/retry`를 사용한다.

규칙:

- 사용자가 새 답변을 보낸 retry와 같은 답변 재실행 retry를 분리한다.
- 같은 답변 재실행은 duplicate signature guard와 충돌할 수 있으므로 retry endpoint가 필요하다.
- retry 시작 시 `PlanningView.clearFailure()`와 `ProjectView.clearFailure()`를 수행한다.

### Generation Retry

현재 action:

- `POST /api/v1/projects/{projectId}/generations`
- `GET /api/v1/projects/{projectId}/generations/{generationRequestId}`

권장 retry:

- 실패한 `generationRequestId`를 재사용하지 않는다.
- "다시 생성" 버튼은 새 `POST /generations`를 호출하고 새 `generationRequestId`를 받는다.

규칙:

- source가 `generation`이고 retryable이면 `project.status=FAILED`여도 generation retry를 허용해야 한다.
- 조건:
  - `currentStep=GENERATION`
  - active approved brief가 존재
  - `GenerationView.failureRetryable=true`
- 새 generation request 생성 시 project status를 `GENERATION_IN_PROGRESS`로 전환한다.
- stale `GenerationView.failure`와 `ProjectView.failure`를 clear한다.
- 이전 failed `GenerationRequest`는 FAILED로 유지한다.

## Implementation Plan

### Phase 1. Failure Source Mapping Fix

Repo: `bukae-ai`

Files:

- `src/platform/workflows/persistence_payloads.py`
- `tests/test_project_persistence_payloads.py`

Changes:

- `_source_from_signal()`에서 planning operation을 intake보다 먼저 판정한다.
- 아래 operation은 `source=planning`으로 고정한다.
  - `handle_intake_submission`
  - `handle_planning_message`
  - `handle_brief_revision_request`
- `submitIntake + handle_intake_submission + current_step=PLANNING` payload test를 추가한다.
- 기존 `source=intake`가 필요한 고정 입력 단계 실패와 구분한다.

Acceptance:

- PT1 failure persistence payload의 `source`가 `planning`이다.
- `failureStage`는 `PLANNING` 또는 current step 기반 값으로 유지된다.
- Spring `recordProjectFailure()`가 `PlanningView`를 갱신할 수 있다.

### Phase 2. Retryable LLM Failure Taxonomy

Repo: `bukae-ai`

Files:

- `src/platform/workflows/failure_classification.py`
- `tests/test_failure_classification.py`
- `docs/product/failure-surfaces.md`

Changes:

- LLM provider/transient 키워드를 별도 category로 분리한다.
  - `llm_timeout`
  - `llm_rate_limited`
  - `llm_provider_unavailable`
  - `llm_structured_output_failed`
  - `llm_contract_failed`
- 기존 generic `timeout`, `rate_limited`, `connectivity`와 호환되게 summary를 유지한다.
- PT1 오류는 아래처럼 나눈다.
  - provider/timeout/JSON repair exhaustion: retryable true
  - prompt registration missing, schema/code mismatch: retryable false 또는 contract category
  - repeated omitted target slots: MVP에서는 retryable true로 두되 prompt contract alert 대상
- `GenerationGuideLLMError`는 유지하되 category를 더 명확히 한다.
  - `generation_guide_contract_failed`
  - retryable true

Acceptance:

- timeout/rate limit/provider unavailable은 retryable true.
- missing prompt registration은 retryable false.
- PT1 target slot 누락은 정책에 맞게 retryable true 또는 contract category로 명확히 분류된다.
- 테스트가 category/retryable/suggestedAction을 검증한다.

### Phase 3. Workflow Keep-Alive for Retryable Product Failures

Repo: `bukae-ai`

Files:

- `src/platform/workflows/project_workflow.py`
- `src/platform/workflows/models.py`
- `tests/test_project_workflow_runtime.py`
- `tests/test_project_workflow_policies.py`

Changes:

- signal 처리 실패 후 `recordProjectFailure`가 성공했고 `failure.retryable=true`이면 workflow를 즉시 `raise`하지 않는다.
- state에는 실패 context를 유지한다.
  - `last_failed_signal_name`
  - `last_failed_operation_name`
  - `last_failure_category`
  - `last_failure_retryable`
  - `last_failure_summary`
- non-retryable failure는 기존처럼 raise해도 된다.
- persistence 기록 자체가 실패한 경우는 raise한다.
- keep-alive한 retryable failure 이후 같은 stage signal이 들어오면 기존 guard가 허용해야 한다.
- duplicate planning signature guard가 retry를 막지 않도록 PT1 retry와 same-answer retry 경로를 분리한다.

Acceptance:

- retryable generation failure 후 workflow run이 alive 상태로 남는다.
- retryable planning failure 후 retry signal을 처리할 수 있다.
- non-retryable validation/user failure는 기존처럼 workflow failure로 남는다.
- failure persistence 실패는 숨기지 않는다.

### Phase 4. Spring Planning Retry Endpoint

Repo: `bukae-backend`

Files:

- `api-server/src/main/java/com/java/bukae/project/controller/ProjectPlanningController.java`
- `api-server/src/main/java/com/java/bukae/project/controller/docs/ProjectPlanningControllerDocs.java`
- `api-server/src/main/java/com/java/bukae/project/service/ProjectPlanningService.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxService.java`
- `api-server/src/test/java/com/java/bukae/project/service/ProjectPlanningServiceTest.java`

Add endpoint:

```http
POST /api/v1/projects/{projectId}/planning/retry
```

Behavior:

- owned project 검증.
- `project.status=FAILED` and `project.currentStep=PLANNING` 검증.
- `PlanningView.failureRetryable=true` 검증.
- 최신 intake submission 존재 검증.
- stale failure clear.
- project status를 `PLANNING_READY` 또는 `PLANNING_IN_PROGRESS`로 복구.
- planning session 상태를 재시도 가능한 상태로 복구.
- workflow outbox에 planning retry signal enqueue.
- pending `PlanningResponse` 반환.

MVP signal choice:

- 우선 `SUBMIT_INTAKE` signal을 재사용한다.
- payload는 project id만 있어도 Spring persistence activity가 latest intake context를 조회할 수 있는지 확인한다.
- 재사용이 부적합하면 `ProjectWorkflowOutboxSignalType.RETRY_PLANNING`과 `ProjectWorkflowRetryPlanningSignal`을 추가한다.

Acceptance:

- PT1 실패 후 frontend가 `/planning/retry`를 호출할 수 있다.
- retry accepted response에서 failure는 null이다.
- polling은 pending state를 받는다.
- non-retryable planning failure는 400으로 차단된다.

### Phase 5. Spring Generation Retry Allowance

Repo: `bukae-backend`

Files:

- `api-server/src/main/java/com/java/bukae/project/service/ProjectGenerationService.java`
- `api-server/src/test/java/com/java/bukae/project/service/ProjectGenerationServiceTest.java`
- `docs/product/frontend-api-contract.md`

Changes:

- `createGeneration()`의 entry guard를 확장한다.
- 현재 허용:
  - `BRIEF_APPROVED + GENERATION`
  - legacy `BRIEF_REVIEW_READY + BRIEF_REVIEW`
- 추가 허용:
  - `FAILED + GENERATION + GenerationView.failureRetryable=true + approved brief exists`
- 재시도 시 새 `GenerationRequest`를 생성한다.
- 이전 failed generation request는 그대로 둔다.
- `ProjectView.clearFailure()`와 `GenerationView.update(PREPARING...)`을 유지한다.

Acceptance:

- generation LLM 실패 후 "다시 생성" 버튼이 기존 `POST /generations`를 호출해 새 id를 받는다.
- 실패한 request id 조회는 여전히 failed response를 반환한다.
- 새 request id 조회는 pending/completed response를 반환한다.

### Phase 6. Outbox Dead-Letter Failure Surfacing

Repo: `bukae-backend`

Files:

- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxService.java`
- `api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`
- `api-server/src/test/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxServiceTest.java`

Changes:

- outbox가 max attempts를 초과해 DEAD_LETTERED가 되면 project failure로 전파한다.
- category 예:
  - `workflow_dispatch_dead_lettered`
- retryable:
  - Temporal/gateway connectivity면 true
  - invalid workflow state / closed workflow면 retry strategy에 따라 true 또는 false
- source는 signal type에서 계산한다.
  - `SUBMIT_BENCHMARK` -> benchmark
  - `SUBMIT_INTAKE`, `SUBMIT_PLANNING_MESSAGE`, `REQUEST_BRIEF_REVISION` -> planning
  - `REQUEST_GENERATION` -> generation
- product event와 Slack alert를 남긴다.

Acceptance:

- Temporal/gpu worker 장애로 signal dispatch가 계속 실패해도 프로젝트가 무한 pending으로 남지 않는다.
- 프론트는 failure surface를 받는다.
- 운영자는 outbox dead-letter를 Grafana/log에서 볼 수 있다.

### Phase 7. Failure Idempotency Stabilization

Repo: `bukae-backend`

Files:

- `api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`
- `api-server/src/test/java/com/java/bukae/project/runtime/ProjectRuntimeInternalServiceTest.java`

Changes:

- `failureIdempotencyKey()`에서 volatile `occurredAt` 의존도를 낮춘다.
- key 후보:

```text
project:{projectId}
source:{source}
signal:{signalName}
operation:{operationName}
generationRequest:{generationRequestId or none}
planningSession:{planningSessionId or none}
category:{failureCategory}
messageHash:{sha256(errorMessage)}
```

- occurredAt은 metadata에는 저장하되 dedupe key 필수 요소에서 제거한다.

Acceptance:

- 같은 workflow failure가 activity retry로 여러 번 들어와도 failure event가 중복 생성되지 않는다.
- 서로 다른 generation request 실패는 별도 failure로 기록된다.

### Phase 8. Frontend Contract Documentation

Repo: `bukae-backend`

Files:

- `docs/product/failure-surfaces.md`
- `docs/product/frontend-api-contract.md`
- `docs/architecture/ai-backend-contracts.md`
- `docs/architecture/workflow-lifecycle.md`

Document:

- polling stop condition
- retry CTA condition
- stage별 retry endpoint
- response examples
- retry accepted 후 stale failure clear timing
- non-retryable failure UX
- generation retry는 새 `generationRequestId`를 받는다는 점
- PT1 retry는 `/planning/retry`라는 점

Frontend rule:

```ts
if (response.failure) {
  stopPolling();
  showFailure(response.failure);
  if (response.failure.retryable) {
    showRetryButton(resolveRetryAction(response.failure.source, currentStage));
  }
}
```

Acceptance:

- 프론트 담당자가 코드 수정 없이도 어떤 endpoint를 호출해야 하는지 이해할 수 있다.
- 기존 API와 새 retry API의 차이가 문서화된다.

## Test Plan

### bukae-ai Unit Tests

Run:

```bash
cd /Users/sehyeon/bukae/bukae-ai
./venv/bin/python -m unittest tests.test_failure_classification tests.test_project_persistence_payloads tests.test_project_workflow_runtime tests.test_project_workflow_policies
```

Required cases:

- `submitIntake + handle_intake_submission` failure source is `planning`.
- transient LLM failure is retryable.
- prompt registration missing is non-retryable or explicit contract category.
- generation guide contract failure is retryable.
- retryable failure after persistence does not close workflow.
- non-retryable failure keeps existing fail-close behavior.

### Spring Unit Tests

Run:

```bash
cd /Users/sehyeon/bukae/bukae-backend/api-server
./gradlew test --tests com.java.bukae.project.runtime.ProjectRuntimeInternalServiceTest
./gradlew test --tests com.java.bukae.project.service.ProjectPlanningServiceTest
./gradlew test --tests com.java.bukae.project.service.ProjectGenerationServiceTest
./gradlew test --tests com.java.bukae.project.workflow.ProjectWorkflowOutboxServiceTest
```

Required cases:

- planning failure source updates PlanningView.
- `/planning/retry` rejects non-retryable failure.
- `/planning/retry` accepts retryable PT1 failure and clears stale failure.
- failed generation with retryable GenerationView allows new createGeneration.
- outbox dead-letter records project failure.
- failure idempotency does not duplicate events on repeated callback.

### Integration Smoke

Manual or scripted scenario:

1. Force PT1 structured output failure.
2. Confirm `GET /planning` returns 200 with `failure.source=planning`.
3. Confirm `failure.retryable=true` for retryable LLM category.
4. Call `POST /planning/retry`.
5. Confirm response has `failure=null` and pending status.
6. Confirm workflow receives retry signal.
7. Force generation guide failure.
8. Confirm `GET /generations/{failedId}` returns failure.
9. Call `POST /generations`.
10. Confirm new `generationRequestId`.

## Rollout Plan

1. Implement source mapping fix first.
2. Implement tests for failure classification.
3. Implement workflow keep-alive only for retryable failures.
4. Implement Spring planning retry endpoint.
5. Implement generation retry allowance.
6. Implement outbox dead-letter failure surfacing.
7. Update docs.
8. Run local tests.
9. Commit/push backend and AI changes separately if both repos change.
10. Deploy backend through GitHub Actions.
11. Pull AI repo on GPU server and restart worker if AI code changes.

## Deployment Notes

### Backend

- Normal path:
  - local commit/push
  - GitHub Actions deploy API
  - verify `/actuator/health`
  - verify monitoring dashboard

### AI Worker

- Normal path:
  - local commit/push
  - GPU server `git pull`
  - restart worker process/systemd/tmux target according to current runtime setup
  - confirm Temporal worker heartbeat and activity metrics

No DB migration is expected if only service logic and docs change. If a dedicated retry signal/outbox enum is added, Hibernate update can handle enum/check changes only if DB DDL mode permits it. If check constraints block enum insertion, adjust table check constraint or recreate schema in non-production as currently allowed.

## Risks

### Workflow Keep-Alive Risk

If workflow does not raise on retryable failures, Temporal history keeps the workflow open longer. This is acceptable for project lifecycle workflows but should be monitored.

Mitigation:

- continue-as-new threshold can be added later.
- max project age / terminal state cleanup can be added later.

### Duplicate Retry Risk

Users can click retry multiple times.

Mitigation:

- disable button while retry request is pending.
- backend dedupe outbox key.
- project status `*_IN_PROGRESS` blocks duplicate request.

### Stale Failure Risk

If failure is cleared before signal dispatch succeeds, UI may show pending forever if dispatch dead-letters.

Mitigation:

- outbox dead-letter failure surfacing.
- retry accepted event and outbox id visible in logs.

### Misclassified LLM Failure Risk

Some contract failures may be marked retryable and repeatedly fail.

Mitigation:

- max attempt count.
- AI observability event by prompt/category.
- Grafana panel for repeated `llm_contract_failed`.

### Frontend Compatibility Risk

Adding `/planning/retry` does not break existing frontend. Generation retry can reuse existing `POST /generations`.

Mitigation:

- document API contract.
- keep existing failure response shape.
- do not remove existing fields.

## Acceptance Criteria

- PT1 LLM failure appears in planning failure surface, not only project failure.
- retryable PT1 failure can be retried from frontend without creating a new project.
- generation guide LLM failure can be retried by creating a new generation request.
- workflow does not become unrecoverable after retryable LLM failure.
- outbox dispatch dead-letter becomes visible to user and operator.
- failure dedupe is stable across activity retries.
- docs clearly describe frontend polling and retry behavior.
- all targeted unit tests pass in both repos.

## Open Decisions

1. PT1 target slot omission after prompt repair:
   - Option A: retryable `llm_contract_failed`
   - Option B: non-retryable `planning_pt1_failed`
   - Recommendation: Option A for MVP, because user-facing retry is expected and prompt quality is still evolving.

2. Planning retry signal:
   - Option A: reuse `SUBMIT_INTAKE`
   - Option B: add `RETRY_PLANNING`
   - Recommendation: Option B if implementation cost is acceptable. It is clearer and avoids semantic confusion.

3. Workflow failure behavior:
   - Option A: keep alive for retryable failures
   - Option B: fail-close and restart workflow on retry
   - Recommendation: Option A for MVP. It is simpler and aligns with current signal policy.
