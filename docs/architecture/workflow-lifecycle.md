# Workflow Lifecycle

## Typed terminal failures (2026-11-12)

- New reference/ideation executions preserve `KOREAN_NARRATIVE_REQUIRED`, `MODEL_OUTPUT_INVALID`, `PROVIDER_TEMPORARY_ERROR`, existing provider/source/input/duration codes into `ReferenceFailure`; unknown or malformed failures remain `INTERNAL`. All stored enum names fit the existing 40-character failure column. No schema migration or historical backfill is performed.
- Individual AI uses `REFERENCE_ANALYSIS_FAILURE` / `reference-analysis-error.v1` with exact `{schemaVersion,code,retryable,referenceAnalysisId,sourceId,applicationAttempt,stage}`. Existing source-materialization/input/metadata/duration envelopes retain exact `{schemaVersion,code,retryable,referenceAnalysisId,sourceId,durationSec,maxDurationSec,applicationAttempt}` and are mapped to `MATERIALIZATION` only for their existing codes. Restriction errors still require `MATERIALIZATION` and `retryable=false`.
- Ideation AI uses `ReferenceIdeationFailure` / `reference-ideation.activity-error.v1` with exact `{schemaVersion,code,retryable,referenceIdeationId,sourceIds,workflowId,runId,applicationAttempt,stage}`. Backend validates analysis identity, ordered sources, workflow/run identity, integral attempt 1–2 and stage `VALIDATION|GEMINI|INTERNAL`. Invalid envelopes fail closed to `INTERNAL`; raw provider messages never drive classification or public text.
- Workflow markers `reference-terminal-failure-v1` and `ideation-terminal-failure-v1` preserve old classification/activity payload semantics on replay. Keep both markers when rolling back; older binaries without the new enum names cannot safely read newly stored failures.
- Terminal AI retry flags remain internal orchestration information. Public manual retryability is computed separately under the opt-in error contract. AI activities remain max one Temporal attempt, persistence keeps its existing bounded retry policy, cancellation/terminal fencing and prepared-source cleanup stay unchanged.


## 표시 썸네일 URL 폐기 (2026-10-01)

- API history/project/ideation의 `thumbnailUrl`은 null이다. 저장된 과거 thumbnail key가 있어도 표시용 Storage signing을 호출하지 않는다.
- Common `thumbnailMosaic`는 provider embed 호환성을 위해 sourceId/platform 순서를 유지하고 각 슬롯의 thumbnailUrl만 null로 반환한다. 선택된 reference lineage/order/ownership 검증 및 selectedReferences는 유지한다.
- AI `privateThumbnail` schemaVersion과 nullable thumbnailStorageKey 입력 shape를 유지한다. 과거 worker가 key를 보내면 기존 owner-key 검사와 저장을 유지한다. DB key/object를 삭제하지 않는다.
- 실제 capture image URL hydration과 그 Storage 소비자는 유지한다.


## 현재 실행 정책 (2026-09-30)

- 활성 생성 흐름은 `POST /api/v1/reference-analyses`, `POST /api/v1/reference-ideations`다. Reference 분석과 ideation workflow/activity, plan admission, 결과/이력/PDF 조회 및 ownership 검증을 유지한다.
- `POST /api/v1/projects`, 프로젝트 reference-template-preparations 및 generation 생성은 admission, DB 쓰기, Temporal 호출 전에 표준 오류 `PROJECT_EXECUTION_RETIRED` / HTTP 410을 반환한다.
- ProjectWorkflow gateway start와 모든 구형 signal, outbox enqueue, 내부 실행 context와 성공/progress callback을 폐기한다. `project-persistence` activity 구현/worker 등록도 제거한다. reference lifecycle/persistence WorkerFactory는 유지한다.
- 구형 outbox의 PENDING/FAILED 및 lease가 만료된 DISPATCHING은 배치로 DEAD_LETTERED 처리한다. 스케줄러는 Temporal enabled 값과 무관하게 실행하고, 이미 DISPATCHED인 구형 작업도 `PROJECT` / `IN_FLIGHT` plan operation 조회로 정리한다. `REFERENCE_ANALYSIS` / `IDEATION`은 정리 대상이 아니다.
- 정리는 owner/project 잠금과 기존 `PlanAccessService.fail`을 사용한다. 실패 처리의 멱등성, 취소, 회원탈퇴 fencing을 유지한다. 결제·권한 정책, 기존 테이블/결과 행을 변경하지 않는다. 일괄 DB migration이나 drain/replay 보존은 수행하지 않는다.
- 저장 결과의 기존 GET/이력/PDF/삭제·retention 경계와 프로젝트 취소는 유지한다. 내부 `recordProjectFailure`는 기존 terminal cleanup 용도로 유지한다.

- 사용되지 않는 구형 project benchmark→reference snapshot 생성 helper/factory와 project lifecycle/persistence queue 설정을 제거했다. 기존 `PROJECT_BENCHMARK` origin 행·thumbnail·history 조회는 유지한다. Worker startup/diagnostics는 현재 reference/ideation queue를 표시한다.

## 과거 ProjectWorkflow 계약 (보존 자료)

아래 단계·signal·callback 설명은 과거 저장 데이터 해석용이다. 구형 실행을 재활성화하는 계약이 아니다.


## 폐기한 진입 경로와 유지 경계

- 프로젝트 benchmark 제출 서비스와 intake/planning/brief 공개 API 및 전용 응답 DTO는 제거됐다. 이들의 전용 outbox enqueue도 제거됐으며 신규 사용자 흐름으로 설명하지 않는다.
- Direct Reference guide의 service, recovery scheduler, workflow-start event listener/publisher, 전용 context assembler 및 생성 factory는 제거됐다.
- project 생성/취소, 일반 generation 요청/조회, reference template preparation, 공용 Temporal dispatch/activity 및 저장 결과 조회는 유지한다.
- 아래 planning/benchmark 상태·callback 규칙은 남은 내부 소비/저장 경계다. 폐기 API의 신규 요청을 허용한다는 뜻이 아니다.
- DB 테이블·컬럼·과거 행은 이 코드 정리에서 삭제하거나 변환하지 않는다.

## backend 책임

- 단계별 write model과 project status를 유지한다.
- workflow signal을 올바른 시점에 보낸다.
- workflow outbox dedupe는 사용자/API command identity와 runtime attempt identity를 분리한다.
- `attemptId`, `__retryAttemptId`, trace id, timestamp 같은 volatile field는 outbox dedupe hash에 직접 반영하지 않는다.
- 같은 semantic command가 중복 제출되면 기존 outbox row를 재사용하고, 명시적 retry command는 기존 실패 command와 분리한다.
- 결과와 failure를 projection/API로 노출한다.
- retryable AI failure는 frontend가 같은 단계에서 재시도할 수 있도록 projection failure와 retry action을 함께 제공한다.
- 저장된 planning 실패 surface는 `planning`으로 기록한다.
- generation retry는 실패한 request를 재사용하지 않고 새 generation request를 만든다.
- planning result/failure callback은 `attemptId`가 현재 active attempt와 일치할 때만 projection을 변경한다.
- generation result/failure callback은 `generationRequestId`가 현재 active generation view와 일치할 때만 projection을 변경한다.
- stale callback은 정상적인 비동기 지연으로 보고 project 상태를 변경하지 않는다.
- benchmark 분석 구조 검증 실패는 `recordProjectFailure` activity가 요청의 `benchmarkSubmissionId`에 정확히 연결된 project/submission/view를 `FAILED`로 투영한다. 중첩 Temporal payload와 offset timestamp는 activity 경계에서 정규화하고 machine field는 저장 길이에 맞춘다. lock 순서는 `account advisory lock → project FOR UPDATE → submission FOR UPDATE`다.
- 동일 failure callback은 `project_failure:v2` runtime callback receipt를 기준으로 멱등 처리한다. 이미 receipt가 있으면 `NOOP_DUPLICATE` acknowledgement를 반환하고 failure event, telemetry, 이용 상태 변경을 다시 만들지 않는다.
- benchmark ID가 없는 legacy callback은 `ANALYZING` submission 후보가 정확히 하나인 경우에만 호환 처리하고, 0개/복수면 fail-closed한다. acknowledgement의 `benchmarkSubmissionId`에는 generationRequestId를 넣지 않는다.
- 실패 callback은 접수된 plan operation의 상태와 FAILED projection을 같은 트랜잭션에서 변경한다. DB 오류는 재시도 대상으로 남긴다.

## Common reference lifecycle

- Legacy Common admission/write execution is retired. Existing Common rows and history/detail reads remain unchanged for audit and display; no old row conversion is performed.
- The reusable Common workflow/dispatch names now form the reference-ideation execution boundary only. Legacy contract rows are rejected before DB status marking, lease recovery/claim, or AI invocation.
- Reference ideation runs on `reference-intelligence-lifecycle` and persists on `reference-intelligence-persistence`. Admission records Pro use and durable resource access in the dispatch transaction. Terminal callbacks acquire the account advisory lock before result/dispatch locks and finish the admitted operation atomically with the result. Failed operations cannot be completed by late success.
- The persistence worker has its own activity limit (`APP_TEMPORAL_PERSISTENCE_MAX_CONCURRENT_ACTIVITIES`, default 16); this does not change AI slots or admission limits. Reference/ideation persistence activities allow 120 seconds per attempt, with the existing five-attempt/five-minute retry budget.
- Persistence callback transaction roots use a 30-second Spring/Hibernate statement budget and a 45-second JDBC socket timeout through COMMIT. These are not a hard total wall-clock deadline; joined transactions retain their outer timeout. A lost COMMIT response has an unknown outcome, so existing terminal, account, and settlement fences remain authoritative on replay. The connection's original timeout is restored before reuse; unchanged JSON columns are omitted from analysis UPDATEs.

## Renewal recovery and Reference admission

- Successful subscription renewal is finalized by one local transaction after provider I/O: account lifecycle lock → renewal attempt → source subscription → payment transaction. The replacement subscription uses the immutable renewal snapshot; a late or contradictory provider callback remains `REVIEW_REQUIRED`.
- Renewal reconciliation is target-only, max-one, and query-only. It claims the exact reviewed attempt once, calls the provider outside the database transaction, never calls `chargeBilling`, and settles only a validated `DONE` response with matching order, amount, currency, and payment identity.
- Individual reference analysis reserves a Beta trial slot or records Pro use at admission. The operation is completed or failed with result persistence; credit-ledger recovery controls are removed.

## Reference source text and title

- New workflows use `Workflow.getVersion("reference-source-text-v1", DEFAULT_VERSION, 1)` to send optional `includeSourceText=true` to `fetchReferenceMetadata`. Replays of older histories preserve their previous activity inputs.
- Opted-in `reference-metadata.v1` responses include `sourceText: string | null`: YouTube `snippet.title`, Instagram `caption`, or Clockworks TikTok `text`. Backend forwards this original text unchanged in `analysisRequest.source.sourceText`; a missing field from an older AI remains compatible. It is a sibling of `preparedSource`, whose closed schema does not change.
- Metadata authorization fills only a blank `ReferenceAnalysis.title` from the first nonblank trimmed source-text line, at most 200 UTF-16 units without splitting a surrogate pair. Explicit user titles and subsequent renames win; metadata and reference-history rename share the row lock. No raw-text entity column or migration is added.
- Provider text is untrusted prompt context, not an instruction or observed video evidence. Legacy local-download rollback may return null text without another provider request. Deploy compatible AI before Backend; rollback must retain the new workflow version-marker compatibility for histories already started.

## Reference prepared source handoff

- `ReferenceAnalysisPipelineWorkflow`는 metadata scheduling 전에 `Workflow.getVersion("reference-prepared-source-v1", DEFAULT_VERSION, 1)`로 실행 경로를 고정한다. 기존 history는 요청/활동 순서를 유지한다.
- 새 실행의 `fetchReferenceMetadata` 요청은 optional `includePreparedSource=true`를 포함한다. AI가 반환한 optional `metadata.preparedSource`는 `reference-prepared-source.v1` transport이며 `referenceAnalysisId`, `sourceId`, `originalUrl`, `platform`, `mode=apify_external_uri`, `fileUri`, `mimeType`, `durationSec`, `selectedField`, `kvsStoreId`, `kvsRecordKey`를 담는다. 토큰은 담지 않는다.
- Backend는 `preparedSource`를 authorization metadata에서 제거해 기존 원본 metadata만 저장하고, 분석 요청의 top-level `preparedSource`로 전달한다. canonical result bundle, public API, DB schema는 바뀌지 않는다. artifact가 없으면 기존 분석을 실행한다.
- 새 경로의 metadata 및 artifact 재사용 분석 활동은 heartbeat timeout 30초와 `WAIT_CANCELLATION_COMPLETED`를 적용해 취소 완료까지 기다린다. artifact가 없는 분석은 기존 heartbeat 없는 activity options를 유지한다. artifact가 있으면 성공·실패·취소의 finally에서 detached cancellation scope로 AI queue의 `cleanupReferencePreparedSource`를 실행한다. cleanup timeout은 start-to-close 30초/schedule-to-close 60초, 최대 1회다. 오류는 원래 terminal 결과를 바꾸지 않는다.
- cleanup 요청은 `{schemaVersion:reference-prepared-source.v1, referenceAnalysisId, sourceId, originalUrl, platform, preparedSource}`, 응답은 `{cleanupAttempted:true}`다. TikTok KVS DELETE는 best-effort이고 Instagram은 no-op이다. 재사용 분석의 외부 삭제는 workflow cleanup이 소유하며 legacy 분석은 AI engine이 소유한다.
- rollout은 AI 먼저, Backend 다음이다. 구 AI 응답의 artifact 부재는 호환되지만 새 Backend cleanup activity는 AI에 먼저 등록해야 한다.
