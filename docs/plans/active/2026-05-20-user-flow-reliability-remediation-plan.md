# User Flow Reliability Remediation Plan

Date: 2026-05-20

Status: Active plan - P0/P1 code guards mostly implemented, source-auth/dashboard rollout remains

Owner repos:

- `bukae-backend`
- `bukae-ai`

Evidence source:

- Notion page: `2026-05-19 신규 가입자 서비스 이용 분석`
- Local report snapshot: `bukae-backend/docs/reports/bukae_20260519_usage.json`
- Local report markdown: `bukae-backend/docs/reports/2026-05-19-new-user-usage-report.md`
- Loki/API logs for 2026-05-19 KST

## 1. Goal

2026-05-19 신규 가입자 이용 로그에서 드러난 실제 사용자 흐름 문제를 제품/런타임
신뢰성 관점에서 고친다.

목표는 단순히 개별 실패를 줄이는 것이 아니라 다음 네 가지를 동시에 만족하는 것이다.

1. 사용자가 잘못된 URL을 넣었을 때 긴 로딩이나 내부 timeout으로 보내지 않는다.
2. AI activity가 성공했는데 DB projection은 갱신되지 않는 상태 불일치를 만들지 않는다.
3. LLM 응답 형식이 조금 어긋나도 사용자 흐름 전체가 불필요하게 실패하지 않는다.
4. 정상적으로 오래 걸리는 benchmark/planning/generation 구간은 사용자와 운영자가 모두
   현재 상태를 이해할 수 있게 만든다.

## 2. Evidence Summary

### 2.1 Project status distribution

2026-05-19 신규 가입자 기준 프로젝트 20개 상태는 다음과 같다.

| Status | Count | Interpretation |
| --- | ---: | --- |
| `FAILED` | 10 | 명시 실패 |
| `INTAKE_READY` | 5 | 벤치마크 완료 후 intake 입력 대기 |
| `BRIEF_APPROVED` | 2 | 최종 브리프 승인 후 generation 요청 대기 |
| `PLANNING_IN_PROGRESS` | 2 | planning 진행/사용자 답변 대기 또는 숨은 정체 |
| `COMPLETED` | 1 | 생성 완료 |

실패 카테고리는 다음과 같다.

| Failure category | Count | Main cause |
| --- | ---: | --- |
| `benchmark_source_auth_required` | 10 | Instagram/TikTok 원본 수집 세션/쿠키 문제 |
| `benchmark_source_too_long` | 6 | 90초 초과 영상 |
| `timeout` | 2 | YouTube 채널/비단건 URL이 yt-dlp duration probe로 넘어감 |
| `planning_pt1_failed` | 1 | LLM readiness 응답 후처리 validation 실패 |

### 2.2 Hidden stuck case

가장 우선순위가 높은 문제는 이성재 프로젝트다.

```text
user: sjleedltjdwo@gmail.com / 이성재
project_id: 8067164a-7d38-4c51-9209-6d9a456174da
DB state: PLANNING_IN_PROGRESS / PLANNING
ProjectView summary: 최종 기획안을 생성 중입니다.
Workflow log state: PLANNING_IN_PROGRESS -> BRIEF_APPROVED, PLANNING -> GENERATION
Root log: stale planning result callback ignored
```

AI activity는 `READY_FOR_APPROVAL` 결과를 정상 반환했다. 하지만 backend persistence가
`callback_attempt_id`와 `active_attempt_id` 불일치로 DB 반영을 무시했다. 그럼에도 Temporal
activity는 성공으로 끝났고, bukae-ai workflow는 persistence 결과가 실제로 DB에 반영됐는지
모른 채 내부 상태를 `BRIEF_APPROVED`로 전환했다.

이 케이스는 정상 대기가 아니다. 사용자에게는 `최종 기획안을 생성 중입니다.`가 계속 보일 수
있는 숨은 정체다.

### 2.3 Long loading cases

정상 처리였지만 사용자가 긴 로딩을 본 구간도 있다.

| Flow | Examples | Observed wait |
| --- | --- | --- |
| Benchmark analysis | shockpower, 서울영상제작과, SEONGSIK NAM, latte, 정민 | 약 50~81초 |
| Planning finalization | 미스터Ju, shockpower | 약 5~8분 로딩성 polling |
| Generation | 박운상 completed case | 약 10분 체감 처리 |

이 구간은 오류는 아니지만, 진행률/단계 안내가 약하면 사용자가 멈춘 것으로 판단할 수 있다.

## 3. Current Code Evidence

### 3.1 Benchmark submit path

Current backend entry:

- `api-server/src/main/java/com/java/bukae/project/service/ProjectBenchmarkService.java`

Current behavior:

- `submitBenchmark()`에서 URL을 normalize하고 platform만 판별한다.
- `BenchmarkPlatformType.OTHER`만 즉시 거부한다.
- YouTube 채널 URL, 프로필 URL, playlist URL 같은 비단건 URL은 여기서 차단되지 않는다.
- 이후 bukae-ai의 `source_materializer`가 yt-dlp로 duration probe를 수행한다.

Impact:

- `https://www.youtube.com/@gugugaga-0oo0` 같은 채널 URL이 API에서 통과한다.
- worker에서 `yt-dlp --dump-single-json --no-playlist --skip-download`가 채널 URL을 해석하다
  timeout으로 실패한다.
- 사용자에게는 구체적인 "개별 영상 URL을 입력하라"가 아니라 timeout성 실패로 보인다.

### 3.2 Benchmark source materialization

Current AI files:

- `bukae-ai/src/platform/benchmark/source_materializer.py`
- `bukae-ai/src/platform/benchmark/engines/gemini_direct_engine.py`

Current behavior:

- direct URL도 `_probe_direct_video_metadata()`를 통해 yt-dlp metadata/duration probe를 한다.
- timeout은 `BenchmarkSourceMaterializationError("yt-dlp timed out while verifying benchmark video duration")`
  로 변환된다.
- 이 오류는 workflow failure category에서 대체로 `timeout`으로 표면화된다.

Impact:

- URL 타입 문제와 실제 네트워크/도구 timeout이 같은 사용자 메시지로 뭉개진다.
- 운영자 입장에서도 `timeout`만 보면 채널 URL 문제인지 일시 지연인지 즉시 구분하기 어렵다.

### 3.3 Planning persistence mismatch

Current backend files:

- `api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectTemporalActivitiesImpl.java`

Current AI files:

- `bukae-ai/src/platform/workflows/project_workflow.py`
- `bukae-ai/src/platform/workflows/workflow_steps.py`
- `bukae-ai/src/platform/workflows/persistence_payloads.py`

Current behavior:

- `ProjectRuntimeInternalService.upsertPlanningResult()`는 stale attempt를 감지하면 로그만 남기고
  `return`한다.
- `ProjectTemporalActivitiesImpl.persistPlanningResult()`의 반환 타입은 `void`다.
- bukae-ai workflow는 `persistPlanningResult` 호출이 예외 없이 끝나면 성공으로 간주한다.
- 이후 `workflow_steps.handle_planning_step()`은 planning result 기준으로 workflow state를 전환한다.

Impact:

- DB에는 반영되지 않았는데 workflow 내부 상태만 전진할 수 있다.
- 운영 로그에는 workflow 성공처럼 보이고, 사용자 화면은 DB projection 기준으로 계속 pending일 수 있다.

### 3.4 PT1 readiness validation

Current AI file:

- `bukae-ai/src/platform/planning/slot_readiness.py`

Observed failure:

```text
planning_readiness.next_question requires slot and question
planning_readiness.reason exceeds 120 chars
slot readiness LLM evaluation failed after 2 attempts
```

Current behavior:

- `planning_readiness.reason`은 `_REASON_MAX_CHARS`를 초과하면 실패한다.
- `next_question` 필드가 비어 있거나 구조가 어긋나면 실패한다.
- repair prompt 재시도 후에도 validation 실패하면 PT1 전체가 실패한다.

Impact:

- Gemini HTTP 호출 자체는 성공했지만 후처리에서 사용자 흐름 전체가 실패한다.
- 해당 로그는 당시 120자 제한에서 발생했다. 현재 코드 기준 reason/reference 계열 제한은
  240자로 늘어난 상태다.

### 3.5 Instagram/TikTok auth failures

Observed:

- `benchmark_source_auth_required`가 가장 많다.
- Instagram/TikTok 원본 접근 세션이 없거나 유효하지 않을 때 benchmark 단계에서 즉시 실패한다.

Current weakness:

- 쿠키/세션 상태가 사용자 요청 전 선제적으로 검증되지 않는다.
- 운영자가 쿠키 만료를 대시보드에서 즉시 보기 어렵다.
- 사용자에게 플랫폼 접근 세션 문제와 본인 입력 문제의 경계가 충분히 명확하지 않을 수 있다.

## 4. Prioritized Remediation

## P0. Planning persistence result contract hardening

Priority: P0

Reason:

- 숨은 정체를 만든 직접 원인이다.
- 사용자는 실패 메시지도 받지 못하고 계속 pending 화면에 남을 수 있다.
- workflow 로그와 DB projection이 갈라지면 운영자가 원인을 찾기 어렵다.

### Required changes

#### Backend

Change `persistPlanningResult` from fire-and-forget `void` semantics to explicit result semantics.

Proposed response shape:

```json
{
  "applied": true,
  "ignored": false,
  "ignoreReason": null,
  "projectStatus": "BRIEF_APPROVED",
  "currentStep": "GENERATION",
  "planningStatus": "READY_FOR_APPROVAL",
  "planningSessionId": "...",
  "attemptId": "..."
}
```

For stale attempts:

```json
{
  "applied": false,
  "ignored": true,
  "ignoreReason": "STALE_ATTEMPT",
  "projectStatus": "PLANNING_IN_PROGRESS",
  "currentStep": "PLANNING",
  "planningStatus": "DRAFTING",
  "planningSessionId": "...",
  "attemptId": "callback attempt id"
}
```

Files likely involved:

- `ProjectTemporalActivities.java`
- `ProjectTemporalActivitiesImpl.java`
- `ProjectRuntimeInternalService.java`
- new or existing internal response DTO under `dto/internal/response`

Implementation details:

1. Introduce `PlanningResultPersistenceResponse`.
2. Make `ProjectRuntimeInternalService.upsertPlanningResult()` return that response.
3. On stale attempt, return `applied=false` instead of silent `return`.
4. On duplicate idempotency claim, return `applied=false`, `ignoreReason=DUPLICATE`, but include current DB state.
5. Upgrade stale callback log from INFO to WARN and include `project_id`, `planning_session_id`,
   `callback_attempt_id`, `active_attempt_id`, `planning_mode`, and `planning_status`.

#### AI workflow

Files likely involved:

- `bukae-ai/src/platform/workflows/project_workflow.py`
- `bukae-ai/src/platform/workflows/workflow_steps.py`
- `bukae-ai/src/platform/workflows/persistence_payloads.py`
- workflow tests under `bukae-ai/tests`

Required behavior:

1. `persist_planning_result()` must return the backend persistence response.
2. `handle_planning_step()` must apply workflow state only if persistence response says `applied=true`.
3. If `applied=false` with `STALE_ATTEMPT`, workflow should not move to `BRIEF_APPROVED`.
4. `ignored=true` must be handled as an explicit no-op outcome, not as a generic exception.
5. It should log a structured warning and keep state aligned with returned DB state.
6. If persistence response is missing or malformed, follow the compatibility policy below instead of
   immediately recording a user-visible project failure.

### Acceptance criteria

- A stale planning result callback cannot advance workflow state to `BRIEF_APPROVED`.
- Loki can search `ignoreReason=STALE_ATTEMPT`.
- DB state and workflow state remain aligned after stale callback.
- `ignored=true` does not enter the generic failure path unless the ignore reason itself is configured
  as fatal.
- Regression test reproduces: finalize result ready, persistence returns stale, workflow remains planning or records retryable failure.

### Compatibility caveat

This is the riskiest change in the plan because it changes the meaning of a Temporal persistence
activity that is currently `void`.

Do not deploy this as a single hard switch.

Required compatibility policy:

1. Backend persistence worker may start returning a structured response, but callers that ignore
   the result must continue to work.
2. bukae-ai workflow must parse the new response when present, but must tolerate `None` for old
   activity history or an older persistence worker during rollout.
3. During the first rollout window, `None` should be treated as legacy optimistic success with a
   structured warning, not as an immediate workflow failure.
4. After all workers are restarted and old open workflow histories are drained or explicitly
   checked, tighten the policy so missing/malformed persistence responses become retryable failures.

Reason:

- Temporal records activity results in workflow history.
- Existing histories may contain `null` for `persistPlanningResult`.
- If new workflow code replays an old history and now treats that historical `null` as fatal, open
  workflows can fail even though the original activity succeeded under the old contract.

Recommended rollout order:

1. Deploy backend support first: return structured response while keeping request shape unchanged.
2. Deploy bukae-ai tolerant reader second: use `applied=true/false` when present, support `None`.
3. Observe Loki for `persistenceResultMissing` or equivalent warning for at least one release window.
4. Only then enforce missing/malformed response as failure.

## P0. Recover known stuck project

Priority: P0

Target:

```text
project_id=8067164a-7d38-4c51-9209-6d9a456174da
user=sjleedltjdwo@gmail.com
```

Recovery options:

1. Preferred: re-run `finalize_planning` through the normal API/workflow path with a fresh attempt id.
2. If re-run is unavailable: create an admin-only repair operation that replays the latest valid planning context.
3. Avoid manual DB-only status update unless brief/project artifacts are verified present and consistent.

Verification:

- `projects.status=BRIEF_APPROVED`
- `projects.current_step=GENERATION`
- `project_views.status=BRIEF_APPROVED`
- `project_views.current_step=GENERATION`
- `brief_versions.status=APPROVED`
- `brief_views` points to the same latest brief version

## P1. Benchmark URL pre-validation

Priority: P1

Reason:

- YouTube channel URL caused a worker-side timeout.
- This is cheaper and clearer to reject at API boundary.

### Backend validation

Add explicit URL type validation after `normalizeUrl()` and platform detection.

Accept:

- `youtube.com/shorts/{videoId}`
- `youtube.com/watch?v={videoId}`
- `youtu.be/{videoId}`
- common mobile/share/query variants that still resolve to one concrete video id
- supported Instagram/TikTok single post/video URL patterns

Reject:

- `youtube.com/@handle`
- `youtube.com/channel/...`
- `youtube.com/c/...`
- `youtube.com/user/...`
- `youtube.com/playlist?...`
- `youtube.com/results?...`
- any URL without a concrete video/post identifier

User-facing message:

```text
채널 URL이 아니라 분석할 개별 영상 URL을 입력해 주세요.
```

Files likely involved:

- `ProjectBenchmarkService.java`
- `SubmitBenchmarkRequest` validation if applicable
- tests for benchmark URL validation

Important implementation constraint:

- Do not validate by strict full-string prefix or a narrow regex.
- Parse the URL and extract canonical platform content id.
- Preserve support for known valid query parameters such as `feature=share`, `si`, `t`, and mobile
  share variants.
- Keep fixture/internal benchmark URLs accepted if current tests rely on them.

Observability constraint:

- If invalid URL is rejected before Temporal dispatch, it will not naturally pass through
  `recordProjectFailure`.
- Decide explicitly whether to:
  1. persist a benchmark validation failure record before throwing, or
  2. treat API validation rejects as a separate API observability stream.
- Do not assume `benchmark_source_invalid_url_type` will appear in shared failure dashboards unless
  one of the above paths is implemented.

### AI-side guard

Even with backend validation, keep a worker-side defensive check in `source_materializer.py`.

Behavior:

- Detect obvious non-single-video URL before yt-dlp.
- Raise a specific materialization error such as `BenchmarkSourceUnsupportedUrlError`.
- Map it to a non-retryable failure category, not generic timeout.

### Acceptance criteria

- `https://www.youtube.com/@gugugaga-0oo0` is rejected before workflow dispatch.
- No yt-dlp process runs for channel/profile/list URLs.
- Failure category is specific and non-retryable.
- Grafana/Loki can distinguish invalid URL type from real timeout.
- Valid single-video share URLs with query parameters remain accepted.

## P1. Benchmark source failure classification

Priority: P1

Reason:

- Current `timeout` category mixes user input problems and actual infrastructure latency.

Proposed categories:

| Category | Retryable | Meaning |
| --- | --- | --- |
| `benchmark_source_invalid_url_type` | false | channel/profile/playlist/search URL |
| `benchmark_source_too_long` | false | duration exceeds policy |
| `benchmark_source_auth_required` | false or operator-action | platform cookie/session missing or invalid |
| `benchmark_source_download_timeout` | true | valid single URL but downloader timed out |
| `benchmark_source_probe_timeout` | true | valid single URL but duration probe timed out |

Required changes:

- Update failure normalization in `bukae-ai` workflow failure mapping.
- Update backend failure persistence/category enum or string handling if currently constrained.
- Update user-facing suggested action text.
- Update dashboard queries to group these categories separately.

## P1. PT1 readiness normalization hardening

Priority: P1

Reason:

- PT1 failed despite successful Gemini HTTP responses.
- At the time of the captured failure, `planning_readiness.reason` exceeded the then-active 120
  character limit.
- Current code already uses a 240 character limit for reason/reference fields.
- The remaining risk is not mainly the length limit; it is that the model can still omit or
  malformed a required `next_question` card after repair.

Required changes:

1. Keep the 240 character contract unless new production logs prove it is still too short.
2. Do not generate rule-based default/fallback PT1 questions in backend or worker normalization.
3. When `next_question` is required but malformed, use only the LLM repair path to obtain a complete
   card.
4. Repair prompt should explicitly require:
   - `next_question.slot`
   - `next_question.question`
   - `next_question.response_type`
   - `next_question.options`
   - `next_question.allow_custom`
   - concise reason under configured limit
5. If repair still fails, fail with a precise retryable contract error rather than synthesizing a
   fallback question.
6. Preserve the raw malformed LLM response in trace/debug data for diagnosis, while keeping
   user-facing failure text concise.

Files likely involved:

- `bukae-ai/src/platform/planning/slot_readiness.py`
- PT1 prompt definitions
- PT1/readiness tests

Acceptance criteria:

- Current 240 character limit is reflected consistently in prompt, schema, validator, and tests.
- Missing or malformed `next_question` is repaired by LLM repair only.
- No deterministic/default PT1 question is generated by rule-based normalization.
- If repair fails twice, the failure category/message clearly identifies PT1 contract failure.

## P1. Instagram/TikTok source auth operational guard

Priority: P1

Reason:

- This is the highest-volume failure type in the report.
- It creates immediate benchmark failure and repeated user retries.

Required changes:

1. Add startup or scheduled cookie/session health check on the GPU/AI worker host.
2. Emit a metric or structured log:
   - `platform`
   - `cookie_file_present`
   - `cookie_file_age_hours`
   - `required_cookie_present`
   - `health_status`
3. Add Grafana panel/alert for source auth health.
4. Before accepting Instagram/TikTok submissions, optionally expose platform availability to API/admin.
5. User-facing failure message should say whether the issue is service-side source access, not user input.

Files likely involved:

- `bukae-ai/src/platform/benchmark/source_materializer.py`
- AI worker startup/health code
- monitoring dashboard JSON
- backend failure surfaces if user message is generated there

Acceptance criteria:

- Expired/missing Instagram cookies are visible before user traffic fails.
- TikTok and Instagram cookie state are separated.
- Operator can search by `benchmark_source_auth_required` and immediately see provider/cookie path/age.

## P2. Long-running flow progress and timeout UX

Priority: P2

Reason:

- Some successful flows still require 50 seconds to 10 minutes.
- Long polling without precise stage text increases perceived failure.

### Backend/API

Ensure every project view exposes:

- current operation type: `benchmark`, `planning`, `generation`
- current stage key
- current stage label
- percent if available
- started_at
- last_heartbeat_at
- elapsed_ms
- retryable failure information if failed

Benchmark already has heartbeat-style stages in AI logs. The plan is to make the same level of observability consistently available through API/project view.

### AI worker

For generation and planning:

- emit stage heartbeat logs consistently
- include `project_id`, `generation_request_id` or `planning_session_id`, `attempt_id`
- include `stage`, `percent`, `elapsed_ms`

### Frontend contract

No frontend implementation in this plan, but API should support:

- "분석이 오래 걸리고 있습니다" after threshold
- "원본 영상을 준비하고 있습니다"
- "AI가 분석 중입니다"
- "기획안을 생성 중입니다"
- "스크립트/가이드를 생성 중입니다"

Acceptance criteria:

- A user waiting 60+ seconds sees a precise stage, not generic spinner only.
- Operators can reconstruct wait time from API logs without manually joining multiple log formats.

## P2. Observability and dashboards

Priority: P2

Required dashboard slices:

1. Failures by `failure_category`
2. Failures by `platform_type`
3. Benchmark source auth health by provider
4. Long-running active projects by current step and elapsed time
5. Stale callback count
6. DB/workflow projection mismatch count

Required log fields:

- `userEmail`
- `userId`
- `projectId`
- `workflowId`
- `runId`
- `attemptId`
- `planningSessionId`
- `generationRequestId`
- `benchmarkSubmissionId`
- `failureCategory`
- `retryable`
- `stage`
- `elapsedMs`

## 5. Risk Register

| Risk | Severity | Where it can break | Mitigation |
| --- | --- | --- | --- |
| Temporal activity return contract change breaks existing workflow histories | High | `persistPlanningResult` currently returns `void`; old histories can replay `null` | Use tolerant AI reader first, treat `None` as legacy during rollout, enforce later |
| Backend and AI deployed out of order | High | AI expects `applied/ignored`, backend still returns `null`; or backend returns DTO while old AI ignores it | Backend-compatible change first, AI tolerant change second, release note with explicit order |
| Stale attempt auto-retry applies an outdated user intent | High | A newer slot answer may legitimately supersede a finalize result | Before retry/recovery, compare planning session id, active attempt id, latest user message timestamp, planning mode, and canonical slot snapshot |
| Manual recovery creates inconsistent project artifacts | High | `projects`, `project_views`, `planning_views`, `brief_versions`, `brief_views` can diverge | Prefer normal workflow replay; if DB repair is used, require dry-run select and post-update consistency checks |
| URL validation rejects valid share URLs | Medium | YouTube/Instagram/TikTok URL patterns and query parameters vary | Parse canonical video/post id instead of strict full-url regex; keep allowlist tests for common share/mobile URLs |
| URL normalization breaks benchmark cache hits | Medium | Same video with different query params may map differently before/after change | Canonicalize to platform + content id for new records; keep old normalized URL fallback for cache lookup |
| Failure category split breaks dashboards or frontend messages | Medium | Existing dashboards may query only `timeout`; frontend may lack text for new categories | Local dashboard panels now include source-specific categories; deploy and verify in Grafana |
| API-level invalid URL rejects bypass shared failure persistence | Medium | `submitBenchmark()` can throw before workflow/persistence failure recording | Either persist validation failure before throwing or build separate API validation dashboard/log query |
| Exact-match retry/category consumers become stale | Medium | Backend services may hard-code retryable categories | Search and update all exact category consumers when new categories are introduced |
| PT1 rule-based fallback violates product/planning policy | High | Normalizer could synthesize a default question not grounded in LLM reasoning | Do not create deterministic/default PT1 questions; use LLM repair only, then fail precisely if still invalid |
| PT1 length policy drifts between prompt/schema/validator | Medium | Prompt says 240 but validator or schema uses another limit | Keep one `_REASON_MAX_CHARS` source and add tests asserting 240-char contract |
| Cookie health checks leak sensitive auth material | High | Instagram/TikTok cookie file inspection/logging | Implemented logs/metrics include only presence, age, required key existence, and health status; tests assert cookie values and local cookie file path are not logged |
| Cookie health probes trigger platform rate limits | Medium | Scheduled external validation against Instagram/TikTok | Use low-frequency local file checks by default; active network probe only manual or very low cadence |
| Progress heartbeat persistence creates DB write amplification | Medium | Benchmark/planning/generation frequent heartbeats | Coalesce updates, throttle by stage change or minimum interval, keep high-cardinality detail in logs |
| Projection mismatch metric is harder than a simple dashboard query | Medium | Workflow state is in Temporal, DB state is in Postgres | MVP: alert on stale callback + DB still planning after threshold; later add reconciler |

## 6. Implementation Sequence

### Phase 0: Compatibility guardrails

Before changing behavior, define and test the cross-repo contract.

1. Define the persistence response shape and `None` compatibility policy.
2. Add AI-side helper that normalizes persistence activity result into:
   - `legacy_missing`
   - `applied`
   - `ignored`
   - `malformed`
3. Add tests for old `None` result, new applied result, new stale result, and malformed result.
4. Add a non-exception no-op path for `ignored=true`, including `STALE_ATTEMPT`.
5. Add structured warnings for legacy/malformed responses without changing user state in the first
   rollout.

### Phase 1: Stop hidden stuck states

1. Add planning persistence response DTO in backend.
2. Return explicit applied/ignored result from `persistPlanningResult`.
3. Update bukae-ai workflow to respect persistence result before state transition.
4. Add regression tests.
5. Recover `8067164a-7d38-4c51-9209-6d9a456174da`.

Release target:

- backend-compatible change first
- bukae-ai tolerant reader second
- strict enforcement only after the compatibility window

Rollback:

- Keep support for both old `None` and new response until old workflow histories are drained or inspected.

### Phase 2: Reject invalid benchmark URLs early

1. Implement backend URL type validator.
2. Add AI-side guard as defense in depth.
3. Add failure category mapping.
4. Decide and implement where API-level invalid URL rejects are persisted or logged for dashboards.
5. Add tests for channel/profile/playlist/search URLs.
6. Add acceptance tests for valid single-video URLs with common query parameters.

Release target:

- backend first for early rejection
- bukae-ai after or together for defense

### Phase 3: Stabilize PT1 readiness

1. Verify prompt/schema/validator all use the current 240 character reason/reference limit.
2. Tighten repair prompt so required `next_question` cards are complete after repair.
3. Keep rule-based/default PT1 question generation explicitly prohibited.
4. Add tests that malformed `next_question` triggers repair and, if still invalid, fails with a
   precise retryable PT1 contract error.

Release target:

- bukae-ai

### Phase 4: Source auth health

1. Add cookie/session health probe.
2. Add structured logs and metrics.
3. Add Grafana/Loki panels and alert.
4. Document cookie rotation runbook.

Release target:

- bukae-ai + monitoring docs/dashboard

### Phase 5: Long-loading UX observability

1. Standardize heartbeat fields.
2. Persist or expose latest operation progress in project view.
3. Add API contract docs.
4. Coordinate frontend stage display after API is stable.

Release target:

- backend + bukae-ai, frontend later

## 7. Test Plan

### Backend tests

- URL validation accepts valid YouTube Shorts/watch/youtu.be URLs.
- URL validation accepts common mobile/share query variants without losing the canonical content id.
- URL validation preserves current fixture/internal URL behavior used by existing tests.
- URL validation rejects YouTube channel/profile/playlist/search URLs.
- API-level invalid URL rejection is visible through the chosen observability path.
- Planning persistence returns `applied=false` for stale attempt.
- Planning persistence returns current DB state in stale/duplicate cases.
- ProjectView and Project status remain aligned after planning result upsert.
- Category consumers that use exact string matches are updated and covered.

Suggested commands:

```bash
cd bukae-backend
./gradlew test
./gradlew compileJava
```

### AI tests

- Workflow does not advance state when planning persistence response says `applied=false`.
- Workflow handles `ignored=true` as explicit no-op, not as generic project failure.
- Workflow handles old `None` persistence response according to compatibility policy.
- Workflow handles malformed persistence response according to the current rollout phase.
- Workflow test covers Temporal-compatible serialization shape of the new persistence response.
- `source_materializer` rejects invalid single-video URL types before yt-dlp.
- PT1 readiness prompt/schema/validator consistently enforce the 240 character contract.
- PT1 readiness does not synthesize fallback/default questions when `next_question` is missing.
- PT1 readiness repair failure produces a precise retryable contract failure.

Suggested commands:

```bash
cd bukae-ai
./venv/bin/python -m unittest discover -s tests
```

### Smoke tests

1. Submit YouTube channel URL: expect immediate invalid input, no Temporal dispatch.
2. Submit valid YouTube Shorts URL: expect benchmark progress and `INTAKE_READY`.
3. Submit too-long video URL: expect non-retryable too-long failure with clear message.
4. Simulate stale planning persistence: expect workflow not to report `BRIEF_APPROVED`.
5. Run a full successful benchmark -> intake -> planning -> generation path.

## 8. Operational Runbook

### Detect stuck planning projection

Search Loki:

```text
{service=~"bukae-ai-worker|api-server"} |= "stale planning result callback ignored"
```

Then compare:

- workflow signal completion state
- `projects.status`
- `project_views.status`
- latest `brief_versions.status`

### Detect long loading

Search by project:

```text
{service=~"bukae-ai-worker|api-server"} |= "<project_id>" |= "pending=true"
```

Also search:

```text
{service=~"bukae-ai-worker|api-server"} |= "<project_id>" |= "PROCESSING"
```

### Detect invalid source URL issues

After implementation:

```text
{service=~"bukae-ai-worker|api-server"} |= "benchmark_source_invalid_url_type"
```

### Detect source auth issues

```text
{service=~"bukae-ai-worker|api-server"} |= "benchmark_source_auth_required"
```

Provider-specific health logs should include `platform=INSTAGRAM` or `platform=TIKTOK`.

## 9. Open Questions

1. Should generation start automatically after `BRIEF_APPROVED`, or remain a user-triggered request?
   - Current evidence says generation is separate API/user action, so `BRIEF_APPROVED / GENERATION`
     without `generation_request` is normal.
2. Should backend reject Instagram/TikTok submissions when worker cookie health is red?
   - This avoids user-facing failures but requires API to know worker/provider health.
3. Should planning stale attempt be retryable automatically?
   - For finalize, an automatic re-fetch and retry may be safe if no newer user edit exists.
4. How long should benchmark/generation loading be considered normal before showing a special UX message?
   - Based on observed data, benchmark threshold could start around 45~60 seconds; generation around 2~3 minutes.
5. How long should the `persistPlanningResult` `None` compatibility window remain?
   - Recommendation: keep it through at least one production deployment cycle and until no active
     2026-05-19-era planning workflows remain.

## 10. Success Metrics

After implementation:

- `stale planning result callback ignored` count should be zero or automatically recoverable.
- `timeout` from YouTube channel/profile URLs should become `benchmark_source_invalid_url_type`.
- `planning_pt1_failed` from the old 120-character reason limit should not recur.
- Missing/malformed PT1 `next_question` should either be repaired by LLM repair or fail with a
  precise contract error; it should not be hidden by rule-based fallback questions.
- Instagram/TikTok auth failures should be visible before user submissions fail.
- Long-running successful flows should have reconstructable stage timeline in logs/API.

## 11. Implementation Progress - 2026-05-20

### Completed in code

#### P0. Planning persistence result contract hardening

Status: Implemented and locally verified.

Backend changes:

- Added `PlanningResultPersistenceResponse`.
- Changed `ProjectTemporalActivities.persistPlanningResult` from `void` semantics to an explicit
  result map.
- `ProjectRuntimeInternalService.upsertPlanningResult()` now returns:
  - `applied=true` when DB/project projection was updated.
  - `ignored=true`, `applied=false` for known no-op cases.
  - `ignoreReason=PROJECT_CANCELLED`, `STALE_ATTEMPT`, `DUPLICATE_RECEIPT`, or `DUPLICATE_RESULT`.
- Stale planning callback logging now carries enough state to diagnose projection mismatch:
  `project_id`, `planning_session_id`, `callback_attempt_id`, `active_attempt_id`,
  `planning_mode`, and `planning_status`.

AI workflow changes:

- Added `PlanningPersistenceResultError`.
- `handle_planning_step()` now applies workflow state only when persistence says `applied=true`.
- `ignored=true` or `applied=false` is treated as explicit no-op and state is aligned to the
  backend-returned `projectStatus/currentStep`.
- Old `None` persistence responses are still accepted as legacy optimistic success for Temporal
  replay and deployment compatibility.
- Malformed non-null persistence responses are classified as
  `planning_persistence_contract_failed`.

Files changed:

- `bukae-backend/api-server/src/main/java/com/java/bukae/project/dto/internal/response/PlanningResultPersistenceResponse.java`
- `bukae-backend/api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`
- `bukae-backend/api-server/src/main/java/com/java/bukae/project/workflow/ProjectTemporalActivities.java`
- `bukae-backend/api-server/src/main/java/com/java/bukae/project/workflow/ProjectTemporalActivitiesImpl.java`
- `bukae-ai/src/platform/workflows/workflow_steps.py`
- `bukae-ai/src/platform/workflows/failure_classification.py`

Acceptance status:

- Stale planning result callback cannot advance workflow state to `BRIEF_APPROVED`: covered by AI
  workflow tests.
- Duplicate planning result returns explicit ignored response: covered by backend runtime tests.
- Old `None` persistence response compatibility remains: covered by AI workflow tests.
- Malformed persistence response is not silently treated as success: covered by AI workflow and
  failure-classification tests.

Remaining for this item:

- Production observation window.
- Later decision on whether to tighten `None` compatibility after old histories drain.
- Known stuck project recovery completed on 2026-05-20.

#### P1. Benchmark URL pre-validation

Status: Implemented and locally verified.

Backend changes:

- Added URL type validation immediately after URL normalization and platform detection.
- YouTube accepted single-content patterns:
  - `youtube.com/watch?v={id}`
  - `youtube.com/shorts/{id}`
  - `youtube.com/live/{id}`
  - `youtube.com/embed/{id}`
  - `youtube.com/v/{id}`
  - `youtu.be/{id}` with share query parameters preserved.
- YouTube channel/profile/search/list patterns are rejected before workflow dispatch.
- Instagram accepted single-content patterns:
  - `/reel/{id}`
  - `/p/{id}`
  - `/tv/{id}`
- TikTok accepted single-content patterns:
  - `/@user/video/{id}`
  - `vm.tiktok.com/{id}`
  - `vt.tiktok.com/{id}`
  - `/t/{id}`
- Platform host detection now uses exact host/subdomain matching, not substring matching. This
  prevents lookalike host mistakes such as `notyoutube.com/watch?v=...`.

AI worker changes:

- Added `BenchmarkSourceUnsupportedUrlError`.
- Added worker-side defensive single-content URL validation before `yt-dlp` probe/download.
- Channel/profile/list URL types do not spawn `yt-dlp`.
- Worker-side validators also require exact host/subdomain match to avoid lookalike host acceptance.

Files changed:

- `bukae-backend/api-server/src/main/java/com/java/bukae/project/service/ProjectBenchmarkService.java`
- `bukae-ai/src/platform/benchmark/source_materializer.py`
- `bukae-ai/src/platform/workflows/failure_classification.py`

Acceptance status:

- `https://www.youtube.com/@gugugaga-0oo0` is rejected before workflow dispatch: covered by
  backend test.
- `https://notyoutube.com/watch?v=abcd1234` is not classified as YouTube: covered by backend test.
- Worker does not call `yt-dlp` for YouTube channel URL: covered by AI test.
- Worker does not call `yt-dlp` for YouTube lookalike host: covered by AI test.
- Valid `youtu.be/{id}?t=...&si=...` remains accepted: covered by backend test.

Remaining for this item:

- Decide whether API-level invalid URL rejects should be persisted as project failure events or kept
  as API validation logs only.
- Add dashboard query/panel for API validation rejects if they remain outside project failure
  persistence.

#### P1. Benchmark source failure classification

Status: Implemented for invalid URL type and planning persistence contract failure.

AI failure classification changes:

- `BenchmarkSourceUnsupportedUrlError` maps to:
  - `failureCategory=benchmark_source_invalid_url_type`
  - `retryable=false`
  - user summary: `채널이나 프로필 URL이 아니라 분석할 개별 영상 URL을 입력해 주세요.`
- `PlanningPersistenceResultError` maps to:
  - `failureCategory=planning_persistence_contract_failed`
  - `retryable=true`
  - user summary: `기획 결과 저장 확인 중 오류가 발생했습니다. 다시 시도해 주세요.`

Remaining for this item:

- Split downloader timeout categories more finely if production logs still mix valid URL probe
  timeouts with infrastructure latency.
- Update Grafana panels to group the new categories explicitly.

#### P1. PT1 readiness normalization hardening

Status: Policy verified in code and tests; no rule-based fallback added.

Verified:

- `_REASON_MAX_CHARS = 240`.
- Prompt instruction, schema, validator, and tests use the 240-character reason/reference contract.
- PT1 tests cover 240-character values for:
  - `planning_readiness.reason`
  - `slot_readiness.{slot}.reason`
  - `slot_readiness.{slot}.follow_up_goal`
  - `planning_readiness.next_question.reference_insight`
- No deterministic/default PT1 question was added in this change set.

Remaining for this item:

- Tighten repair prompt wording further if new production logs show `next_question` omissions after
  the current repair pass.
- Preserve and surface raw malformed response traces in a consistent debug payload if not already
  sufficient in production logs.

### Verification completed

Backend targeted verification:

```bash
cd /Users/sehyeon/bukae/bukae-backend/api-server
./gradlew test --tests com.java.bukae.project.service.ProjectBenchmarkServiceTest --tests com.java.bukae.project.runtime.ProjectRuntimeInternalServiceTest
```

Result: passed.

Backend full regression:

```bash
cd /Users/sehyeon/bukae/bukae-backend/api-server
./gradlew test
```

Result: `BUILD SUCCESSFUL`.

AI targeted verification:

```bash
cd /Users/sehyeon/bukae/bukae-ai
./venv/bin/python -m unittest tests.test_benchmark_source_materializer tests.test_failure_classification tests.test_project_workflow_steps tests.test_project_workflow_runtime tests.test_pt1_question_engine
```

Result: `Ran 107 tests`, `OK`.

AI full regression:

```bash
cd /Users/sehyeon/bukae/bukae-ai
./venv/bin/python -m unittest discover -s tests
```

Result: `Ran 401 tests`, `OK (skipped=5)`.

Notes:

- Backend test output still includes standard Mockito dynamic-agent warnings and Gradle deprecation
  warning. They are not caused by this remediation.
- AI full test output includes expected test-case logs for intentionally malformed Gemini JSON,
  timeout, and PT1 repair paths.

### Additional root cause found - 2026-05-20

Production DB/Loki re-check showed a second, narrower race behind the known stuck project:

1. `finalize_planning` was accepted and dispatched with `attemptId=95fc953a-25d5-48e1-9cfe-dd9a06ca97c6`.
2. A late PT1 `slot_answer` request arrived about 200ms later.
3. The PT1 `slot_answer` branch skipped Temporal as intended, but saved a stale
   `PlanningSession` entity.
4. That stale save restored `active_attempt_id=c52f525e-f076-41cc-94f0-93522de41f41`.
5. The valid finalize callback returned `READY_FOR_APPROVAL`, but backend persistence rejected it
   as `STALE_ATTEMPT` because the active attempt had been reverted.

Code guard added:

- PT1 `slot_answer` now increments `turn_count` with a column-targeted JPQL update and does not
  save the full session entity.
- `planning_workspace_entered` now updates the session only when the current status is still
  `WAITING_FOR_USER`; it cannot overwrite an in-flight `DRAFTING/finalize` attempt.
- Regression tests cover both PT1 no-signal storage and late workspace event behavior.

Local verification:

```bash
./gradlew test --tests com.java.bukae.project.service.ProjectPlanningServiceTest
./gradlew test
```

## 12. Remaining Active Work

This plan should remain active. The code-level P0/P1 guards are implemented, but operational and UX
hardening is not complete.

### P0 status

1. Recover known stuck project: completed on 2026-05-20.

```text
project_id=8067164a-7d38-4c51-9209-6d9a456174da
user=sjleedltjdwo@gmail.com
```

Recovery evidence:

- Re-read current DB state before mutation. Done on 2026-05-20.
- Confirmed latest planning session, latest attempt id, latest user message timestamp, and latest
  generated brief payload. Done on 2026-05-20:
  - Latest planning session: `7b5da23d-e406-43a8-bde2-2295f8c0c12f`.
  - Stale reverted active attempt in DB: `c52f525e-f076-41cc-94f0-93522de41f41`.
  - Ignored finalize callback attempt: `95fc953a-25d5-48e1-9cfe-dd9a06ca97c6`.
  - Latest user finalize message: `finalize_planning` at `2026-05-19 16:31:57 KST`.
  - Latest brief was still `DRAFT` and `project_brief={}` before recovery, so direct status-only
    mutation was not used.
  - Temporal history retained the successful final planning payload from activity
    `handle_planning_message`, scheduled event `59`.
  - Temporal workflow state had already advanced to `BRIEF_APPROVED/GENERATION`, while DB
    projection remained `PLANNING_IN_PROGRESS/PLANNING`.

Applied recovery:

- Extracted the successful final planning payload from Temporal history without re-calling Gemini.
- Guarded DB mutation required:
  - project `PLANNING_IN_PROGRESS/PLANNING`
  - planning session `DRAFTING/finalize`
  - active attempt `f9a3652d-4b3c-4746-b0d4-0022f1d0d3df`
  - latest brief `DRAFT`
  - latest `project_brief={}`
- Reapplied the successful payload to:
  - `projects`
  - `project_views`
  - `planning_sessions`
  - `planning_views`
  - `brief_versions`
  - `brief_views`
  - `project_events`

Post-recovery state:

- `projects.status=BRIEF_APPROVED`
- `projects.current_step=GENERATION`
- `projects.active_brief_version_id=0b0c89c9-e548-41e2-9afc-bd21ff1628f3`
- `planning_sessions.status=APPROVED`
- `planning_sessions.active_attempt_id=95fc953a-25d5-48e1-9cfe-dd9a06ca97c6`
- `brief_versions.status=APPROVED`
- `brief_versions.project_brief` is populated from the successful Temporal planning payload.

2. Production rollout: completed on 2026-05-20.

- Backend deployed: `bukae/bukae-api-server:686c737fa9762b7c89d9d035ea47708fe913e305`.
- API container health: `healthy`.
- `/actuator/health`: `UP`.
- Monitoring smoke: passed.
- `bukae-ai` was already on the compatible worker path and accepted the existing workflow history.
- Keep `None` persistence response compatibility during at least one production deployment cycle.
- Continue watching logs for:

```text
ignoreReason=STALE_ATTEMPT
planning_persistence_contract_failed
benchmark_source_invalid_url_type
```

### P0 remaining

No unresolved P0 implementation item remains in this plan after the 2026-05-20 deployment and
one-off projection recovery. Continue observation for at least one active user flow before closing.

### Production-like Gemini smoke - 2026-05-20

Cost-bearing `bukae-ai` smoke was executed on the GPU host after deployment verification.

Run:

```bash
python scripts/run_reference_planning_smoke.py \
  --run-id codex-full-20260520-ayRk \
  --phase full \
  --url https://www.youtube.com/shorts/ayRk_P7BMnM \
  --duration-sec 30 \
  --variant-count 1
```

Result:

- Benchmark Gemini direct analysis succeeded.
  - `model=gemini-3.1-flash-lite`
  - `finish_reason=STOP`
  - `analysisVersion=temporal.benchmark.v3`
  - `videoTypeGuess=레시피/요리 숏폼`
  - source duration: `13.841s`
  - benchmark scene count: `2`
- PT1 LLM question generation succeeded.
  - question count: `5`
  - no PT1 hard failure.
- PT2 detail readiness succeeded.
- Planning finalize succeeded.
  - `planningMode=finalize`
  - `planningStatus=READY_FOR_APPROVAL`
  - `readyForApproval=true`
  - final `projectBrief` populated.
- Synchronous generation render succeeded.
  - scene count: `4`
  - script length: `701 chars`

Additional async generation LLM smoke was executed because the script's built-in generation phase
uses the synchronous renderer and does not force `generation_filming_guide_prompt`.

Result:

- `render_generation_result_async()` succeeded with `GENERATION_LLM_GUIDE_ENABLED=true`.
- `generation_filming_guide_prompt` succeeded.
  - `finish_reason=STOP`
  - `prompt_tokens=8460`
  - `output_tokens=2530`
  - logged estimated cost: `$0.00591000`
- Duration repair prompt ran once and succeeded.
  - prompt: `generation_filming_guide_duration_repair_prompt`
  - `finish_reason=STOP`
  - `prompt_tokens=8694`
  - `output_tokens=2530`
  - logged estimated cost: `$0.00596850`
- Final async generation output:
  - scene count: `4`
  - roles: `hook`, `problem`, `proof`, `cta`
  - duration sum: `22.5s`
  - maximum duration: `30.0s`
  - coverage complete: `true`
  - script length: `909 chars`
  - output file: `/home/bukae/bukae-ai/temp/reference_planning_smoke/codex-full-20260520-ayRk/06_generation_async_llm.json`

Interpretation:

- The production-critical Gemini paths used in benchmark, PT1 readiness/question generation, and
  async generation guide are currently functional.
- The duration contract behaves as intended for this sample: output does not force 30 seconds and
  remains under the maximum duration while covering the required content.
- The repair prompt still triggered once. This is acceptable as a guardrail, but should be watched
  as a quality/cost signal if it becomes frequent.

### P1 remaining

1. API invalid URL observability decision:

- Option A: record a project/benchmark validation failure before throwing.
- Option B: keep it as API validation logs and add a dashboard query for the warning log.

Current implementation uses API rejection and structured warning logs. It does not yet persist an
internal project failure event for invalid URL input.

2. Instagram/TikTok source auth guard:

- Code implemented in `bukae-ai` on 2026-05-20.
- Worker startup and scheduled checks now emit safe source-auth health logs for Instagram/TikTok:
  platform, configured/present/readable flags, required-cookie existence, cookie age, max age,
  and health status.
- Prometheus gauges were added for source auth health, cookie file presence, required-cookie
  presence, and cookie file age.
- Cookie values and local cookie file paths are not logged or exported.
- Grafana panels were added locally on 2026-05-20.
- Remaining: deploy to GPU worker/API monitoring host and confirm panel data after worker restart.

3. Failure category dashboard update:

- Add panels for:
  - `benchmark_source_auth_required`
  - `benchmark_source_too_long`
  - `benchmark_source_download_timeout`
  - `benchmark_source_probe_timeout`

`benchmark_source_invalid_url_type` remains visible through the failure investigation Loki
panel only until API-level validation failures are persisted as internal failure events.

Code status:

- `benchmark_source_download_timeout` and `benchmark_source_probe_timeout` were added in
  `bukae-ai` on 2026-05-20.
- Grafana/Loki dashboard panels were added locally on 2026-05-20.
- Remaining: deploy to GPU worker/API monitoring host and confirm panel data after worker/API traffic.

### Latest local verification - 2026-05-20

AI targeted verification:

```bash
cd /Users/sehyeon/bukae/bukae-ai
./venv/bin/python -m unittest tests.test_source_auth_health tests.test_metrics tests.test_temporal_worker tests.test_failure_classification tests.test_benchmark_source_materializer
```

Result: `Ran 60 tests`, `OK (skipped=2)`.

AI full regression:

```bash
cd /Users/sehyeon/bukae/bukae-ai
./venv/bin/python -m unittest discover -s tests
```

Result: `Ran 415 tests`, `OK (skipped=5)`.

Monitoring dashboard JSON validation:

```bash
cd /Users/sehyeon/bukae/bukae-backend
python3 -m json.tool ops/monitoring/grafana/dashboards/bukae-failure-investigation.json
python3 -m json.tool ops/monitoring/grafana/dashboards/bukae-ai-quality.json
```

Result: both dashboard JSON files parsed successfully.

Note: JSON validation does not prove PromQL/LogQL semantic correctness. Production Grafana
query execution remains a rollout verification item.

### P2 remaining

1. Long-running progress exposure:

- Standardize latest operation progress across benchmark/planning/generation.
- Expose stage key, label, percent, started time, heartbeat time, and elapsed time through API.
- Coordinate frontend display after backend/AI contract is stable.

2. Projection mismatch monitoring:

- Add a dashboard or scheduled check for stale callback count and DB/workflow projection mismatch
  candidates.

## 13. Deployment Risk Notes

### Compatibility

The current implementation is intentionally tolerant:

- New backend + old AI: old AI ignores the new return payload.
- Old backend + new AI: new AI accepts `None` as legacy success.
- New backend + new AI: `applied/ignored` contract is enforced for non-null responses.

This makes deployment order low risk, but recommended order is still backend first, then AI.

### Behavioral changes users will see

- YouTube channel/profile/list/search URLs should fail immediately with a clearer invalid-input
  message instead of waiting for worker timeout.
- Valid video URLs with common share parameters should still work.
- Stale planning persistence results should no longer advance Temporal workflow state while DB
  projection stays behind.

### Operational caveats

- This does not fix Instagram/TikTok cookie expiration itself.
- This does not guarantee external downloader success for every valid URL.
- This does not yet improve long-running generation UX.
- This does not automatically recover the known stuck project.
