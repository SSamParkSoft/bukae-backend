# Workflow Signals

## Typed terminal failures (2026-11-12)

- New reference/ideation executions preserve `KOREAN_NARRATIVE_REQUIRED`, `MODEL_OUTPUT_INVALID`, `PROVIDER_TEMPORARY_ERROR`, existing provider/source/input/duration codes into `ReferenceFailure`; unknown or malformed failures remain `INTERNAL`. All stored enum names fit the existing 40-character failure column. No schema migration or historical backfill is performed.
- Individual AI uses `REFERENCE_ANALYSIS_FAILURE` / `reference-analysis-error.v1` with exact `{schemaVersion,code,retryable,referenceAnalysisId,sourceId,applicationAttempt,stage}`. Existing source-materialization/input/metadata/duration envelopes retain exact `{schemaVersion,code,retryable,referenceAnalysisId,sourceId,durationSec,maxDurationSec,applicationAttempt}` and are mapped to `MATERIALIZATION` only for their existing codes. Restriction errors still require `MATERIALIZATION` and `retryable=false`.
- Ideation AI uses `ReferenceIdeationFailure` / `reference-ideation.activity-error.v1` with exact `{schemaVersion,code,retryable,referenceIdeationId,sourceIds,workflowId,runId,applicationAttempt,stage}`. Backend validates analysis identity, ordered sources, workflow/run identity, integral attempt 1–2 and stage `VALIDATION|GEMINI|INTERNAL`. Invalid envelopes fail closed to `INTERNAL`; raw provider messages never drive classification or public text.
- Workflow markers `reference-terminal-failure-v1` and `ideation-terminal-failure-v1` preserve old classification/activity payload semantics on replay. Keep both markers when rolling back; older binaries without the new enum names cannot safely read newly stored failures.
- Terminal AI retry flags remain internal orchestration information. Public manual retryability is computed separately under the opt-in error contract. AI activities remain max one Temporal attempt, persistence keeps its existing bounded retry policy, cancellation/terminal fencing and prepared-source cleanup stay unchanged.


2026-10-15: source access restriction adds terminal `SOURCE_AGE_RESTRICTED` / `SOURCE_ACCESS_RESTRICTED` codes to the existing typed failure path. Exact new-code details are `{schemaVersion,code,retryable,referenceAnalysisId,sourceId,applicationAttempt,stage}` with `stage=MATERIALIZATION`, `retryable=false`; no new activity/signal or result schema. Backend uses the `reference-source-restrictions-v1` version marker to preserve previous INTERNAL classification on older histories; retain marker compatibility on rollback. Raw provider descriptions are not public messages. See `docs/architecture/ai-backend-contracts.md`.

## 현재 실행 정책 (2026-09-30)

- 활성 생성 흐름은 `POST /api/v1/reference-analyses`, `POST /api/v1/reference-ideations`다. Reference 분석과 ideation workflow/activity, plan admission, 결과/이력/PDF 조회 및 ownership 검증을 유지한다.
- `POST /api/v1/projects`, 프로젝트 reference-template-preparations 및 generation 생성은 admission, DB 쓰기, Temporal 호출 전에 표준 오류 `PROJECT_EXECUTION_RETIRED` / HTTP 410을 반환한다.
- ProjectWorkflow gateway start와 모든 구형 signal, outbox enqueue, 내부 실행 context와 성공/progress callback을 폐기한다. `project-persistence` activity 구현/worker 등록도 제거한다. reference lifecycle/persistence WorkerFactory는 유지한다.
- 구형 outbox의 PENDING/FAILED 및 lease가 만료된 DISPATCHING은 배치로 DEAD_LETTERED 처리한다. 스케줄러는 Temporal enabled 값과 무관하게 실행하고, 이미 DISPATCHED인 구형 작업도 `PROJECT` / `IN_FLIGHT` plan operation 조회로 정리한다. `REFERENCE_ANALYSIS` / `IDEATION`은 정리 대상이 아니다.
- 정리는 owner/project 잠금과 기존 `PlanAccessService.fail`을 사용한다. 실패 처리의 멱등성, 취소, 회원탈퇴 fencing을 유지한다. 결제·권한 정책, 기존 테이블/결과 행을 변경하지 않는다. 일괄 DB migration이나 drain/replay 보존은 수행하지 않는다.
- 저장 결과의 기존 GET/이력/PDF/삭제·retention 경계와 프로젝트 취소는 유지한다. 내부 `recordProjectFailure`는 기존 terminal cleanup 용도로 유지한다.

## 과거 ProjectWorkflow 계약 (보존 자료)

아래 단계·signal·callback 설명은 과거 저장 데이터 해석용이다. 구형 실행을 재활성화하는 계약이 아니다.


## 주요 signal

- benchmark 제출
- intake 제출
  - `category`: Spring이 보존하는 개별 카테고리명
    - `PRODUCT_PROMOTION`
    - `INFORMATION`
    - `REVIEW`
    - `VLOG`
    - `SELF_NARRATIVE`
    - `CHALLENGE_MEME`
    - `INTERVIEW_TALK`
    - `TUTORIAL`
  - payload 주요 필드
    - `frontendCategoryKey`
    - `categoryVariant`
    - `categoryCustom`
    - `faceExposurePlan`
    - `faceExposureCustom`
    - `targetDurationSec`
    - `shootEnvironment`
    - `coreMaterial`
- planning message 제출
  - `planning_workspace_entered`
  - `free_text`
  - `refresh_request`
  - `revision_note`
  - pt.1 질문 카드 응답
  - pt.2 대화 응답
  - `finalize_planning`
- 레퍼런스 템플릿 준비 요청
- brief 승인
- brief revision 요청
- generation 요청

## benchmark failure persistence activity

- activity: `recordProjectFailure`
- input envelope: `{ projectId, payload }`; payload는 `benchmarkSubmissionId`와 `signalName`, `operationName`, `failureStage`, `failureCategory`, `failureSummary`, `retryable`, `suggestedAction`, `source`, `occurredAt`, `errorCode`, `errorMessage`를 포함할 수 있다.
- benchmark source는 지정된 submission/project view를 `FAILED`로 투영하고 `BENCHMARK_ANALYSIS_FAILED` event를 기록한다. ID가 없는 legacy payload는 단일 `ANALYZING` 후보일 때만 처리한다.
- callback receipt idempotency key는 `project_failure:v2` namespace를 사용한다. 이미 있으면 `{status: "NOOP_DUPLICATE", projectId, benchmarkSubmissionId, projectStatus, submissionStatus}` acknowledgement만 반환해 이용 상태/event/telemetry를 재생성하지 않는다.
- 신규 적용 acknowledgement는 `status: "APPLIED"`; 중복/이미 종료된 benchmark callback만 `NOOP_DUPLICATE`/`NOOP_TERMINAL`을 반환한다. 그 밖의 benchmark `NOOP_*` 또는 알 수 없는 status는 fail-closed한다. benchmarkSubmissionId는 benchmark ID만 담고 generation/planning에는 null이다.
- reservation이 없는 failure는 refund 없이도 terminal projection을 커밋하고, 내부 errorMessage/JSON/trace는 사용자 응답에 노출하지 않는다.

## 사용자 경험 매핑

- benchmark 제출
  - URL 입력 및 멀티모달 분석 시작
  - Supabase Storage가 설정된 경우 AI worker는 원본 영상 asset storage key를 benchmark analysis payload에 포함한다.
  - backend는 조회 시 해당 storage key를 fresh signed URL로 변환해 `normalized_analysis_tabs.source.video.public_url`에 노출한다.
- intake 제출
  - 기획 프리세팅 수집 완료
  - MVP에서는 heavy planning이 아니라 fast pt.1 질문 생성만 시작
  - `payload.selectedCreationMode=reference_template`은 intake raw/normalized payload에 보존되며 project는 `PLANNING_READY` / `PLANNING`으로 전이된다.
- planning message 제출
  - `slot_answer`: pt.1 질문 카드 응답 저장 / 경량 병합
  - `planning_workspace_entered`: pt.2 진입 기록. heavy planning 시작 트리거가 아니며 Temporal signal을 보내지 않는다.
  - `free_text`, `revision_note`, `refresh_request`: pt.2 detail-gap 대화 응답, 기획 방향 재제안 요청
  - `reference_template_slot_values`: 레퍼런스 템플릿 슬롯 값 제출. planning input으로만 전달하며 generation 시작 trigger가 아니다.
  - `finalize_planning`: pt.1/pt.2에서 수집한 정보를 바탕으로 승인 가능한 브리프와 generation blueprint를 만드는 heavy planning 트리거
  - pt.1 질문 LLM이 target slot 일부를 빠뜨린 경우 fallback 질문은 signal이 아니라 AI activity 결과 surface에서 `source=fallback`으로 보강된다.
  - pt.2 답변 payload는 `question_text`, `raw_answer`, `slot_key`, `question_id`를 포함해야 하며, AI worker가 이를 `pt2_context_evidence`로 readiness 평가에 사용한다.
- 레퍼런스 템플릿 준비 요청
  - signal name: `requestReferenceTemplatePreparation`
  - payload: `projectId`, `preparationId`, `benchmarkAnalysisId`
  - AI worker는 `fetchReferenceTemplatePreparationContext` activity로 benchmark profile/DNA/raw payload를 조회한다.
  - 완료 시 `persistReferenceTemplatePreparationResult` activity로 `displayFramework`, `slots`, `sourceMappings`, `generationContext`를 저장한다.
  - backend는 결과 callback 전까지 `PREPARING` 상태를 유지한다.
- brief 승인 / revision
  - 기획안 확정 또는 보정
- generation 요청
  - 승인된 브리프 기준 guide/script artifact 생성 시작
  - optional payload:
    - `selectedCreationMode`: `standard | reference_template`
    - `benchmarkAnalysisId`
    - `referenceTemplatePreparationId`
    - `referenceTemplatePayload`
- `reference_template` 요청의 execution context에는 저장된 preparation 결과와 프론트가 보낸 bounded payload가 함께 포함된다.

## 폐기된 생산 경로

- Direct Reference guide service/recovery/event/context 전용 경로는 제거됐다. 일반 generation signal은 유지한다.
- 프로젝트 benchmark, intake, planning message/refresh, brief 승인/revision의 전용 enqueue 및 공개 API는 제거됐다. 위 signal 명세와 `refresh_request`는 남은 내부 dispatch/소비 payload를 설명하며 신규 공개 API를 의미하지 않는다.

gateway 구현과 ai 저장소의 workflow spec을 함께 참고한다.

## Common reference analysis

- workflow: `CommonReferenceAnalysisWorkflow`
- lifecycle queue: `reference-intelligence-lifecycle`
- persistence queue: `reference-intelligence-persistence`
- AI activity queue: `reference-intelligence-analysis`
- Legacy Common creation, legacy AI/persistence activities, and the `POST /api/v1/history/common` write route are retired. Existing Common rows remain readable through history/detail projections.
- The workflow admits and dispatches only stored `reference-ideation.v1` rows. Its AI activity is `analyzeReferenceIdeation` (exact name), using `reference-ideation-input.v1` → `reference-ideation-activity-result.v1` → `reference-ideation.v1`, with one AI application attempt.
- Dispatch requires `APP_TEMPORAL_ENABLED=true` and `APP_TEMPORAL_REFERENCE_IDEATION_ENABLED=true`; the ideation flag defaults false. Legacy rows are excluded before lease recovery, DB marking, or AI invocation.

## Individual reference analysis V2

- public envelope: HTTP 200 `reference-analysis-response.v2`; nested accepted result: closed `reference_analysis.v2`.
- lifecycle: `QUEUED | METADATA_PENDING | ANALYZING | PERSISTING | COMPLETED | FAILED | EXPIRED`; no `RUNNING` literal.
- duration: `QUEUED`/`METADATA_PENDING` null, `ANALYZING`/`PERSISTING`/`COMPLETED` known positive, `FAILED`/`EXPIRED` known positive or null. Unknown `ANALYZING`/`PERSISTING` duration is rejected/not admitted.
- stored completed V1 projects to `FAILED` with `REFERENCE_ANALYSIS_VERSION_UNSUPPORTED`, null result, and is omitted from ordinary/combined/completed-only history and guide/report/PDF/player surfaces.

### Unlimited plan operations

- Reference admission reserves a Beta trial slot or records Pro use. Persistence/failure finishes the same operation atomically with result state under the account advisory lock.
- `RECOVERY_DEFERRED`, credit acknowledgements and exact credit-recovery controls are removed. Workflow queues and AI input/result schemas remain unchanged.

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

## Reference source metadata snapshot (2026-10-27)

- Existing `reference-metadata.v1` activity result optionally includes `sourceMetadata` with `schemaVersion=reference-source-metadata.v1` and UTC `collectedAt`. No new activity, paid request, refresh, or backfill is introduced; canonical `reference_analysis.v3` remains unchanged.
- Backend authorization re-whitelists the snapshot after existing owner/account/admission/terminal/replay guards and persists nullable `reference_analyses.source_metadata` JSONB, separately from `result_payload`. Invalid envelope omits enrichment without failing core analysis. Apply operator SQL `ops/database/2026-10-27-reference-source-metadata.sql` before deploying the entity; the application does not apply it automatically.
- Optional nonnegative signed-64-bit `viewCount`, `likeCount`, `commentCount`, `shareCount`, `saveCount` retain real zero and omit missing/invalid values. Decimal digit strings are accepted. `viewCountSource` accepts only `playCount`, `videoPlayCount`, `videoViewCount`, `statistics.viewCount`.
- Detail returns typed optional `sourceMetadata` with source `title` (1000), `caption`/`description` (20000 each), ISO publication timestamp, author `{id,username,displayName}` (500 each), up to 50 hashtags (200 each), and up to 10 comments preserving provider order. Comments use `{selection:LATEST|PROVIDER_ORDER,limit:10,returnedCount,items}`; items contain optional id/authorUsername (500), required text (2000), optional likeCount/replyCount/publishedAt/textTruncated. Nested replies and raw provider/transport data are discarded. `truncatedFields` marks bounded source text/collections; `textTruncated` marks shortened comment text.
- Normalized snapshot max is 128 KiB UTF-8. If exceeded, remove `comments`, then `description`, `caption`, `hashtags` until bounded, marking removed fields in `truncatedFields`; retain counters/envelope. Invalid publication timestamps and JSONB-invalid optional strings (NUL or unpaired UTF-16 surrogates) are omitted; malformed required comment text skips that comment. Optional JSON fields serialize absent rather than null; collected empty comments remain distinct from missing comments.
- HTTP detail uses `ReferenceSourceMetadataResponse`; history uses `ReferenceSourceMetadataSummary` (schemaVersion, collectedAt, five counters, viewCountSource only). Source title remains separate from user title. Counts represent collection-time snapshots.
- HTTP and MCP share the service history query. `VIEW_COUNT_DESC`, `LIKE_COUNT_DESC`, `COMMENT_COUNT_DESC`, `SHARE_COUNT_DESC`, `SAVE_COUNT_DESC` filter requested metric presence and owner/platform/status/category/canonical visibility in PostgreSQL before paging; zero is included, missing is excluded. Ties use `created_at DESC NULLS LAST`, then `reference_analysis_id ASC`. Content/count predicates match; existing date sorts retain null-metadata rows.
