# AI Backend Contracts

## Typed terminal failures (2026-11-12)

- New reference/ideation executions preserve `KOREAN_NARRATIVE_REQUIRED`, `MODEL_OUTPUT_INVALID`, `PROVIDER_TEMPORARY_ERROR`, existing provider/source/input/duration codes into `ReferenceFailure`; unknown or malformed failures remain `INTERNAL`. All stored enum names fit the existing 40-character failure column. No schema migration or historical backfill is performed.
- Individual AI uses `REFERENCE_ANALYSIS_FAILURE` / `reference-analysis-error.v1` with exact `{schemaVersion,code,retryable,referenceAnalysisId,sourceId,applicationAttempt,stage}`. Existing source-materialization/input/metadata/duration envelopes retain exact `{schemaVersion,code,retryable,referenceAnalysisId,sourceId,durationSec,maxDurationSec,applicationAttempt}` and are mapped to `MATERIALIZATION` only for their existing codes. Restriction errors still require `MATERIALIZATION` and `retryable=false`.
- Ideation AI uses `ReferenceIdeationFailure` / `reference-ideation.activity-error.v1` with exact `{schemaVersion,code,retryable,referenceIdeationId,sourceIds,workflowId,runId,applicationAttempt,stage}`. Backend validates analysis identity, ordered sources, workflow/run identity, integral attempt 1–2 and stage `VALIDATION|GEMINI|INTERNAL`. Invalid envelopes fail closed to `INTERNAL`; raw provider messages never drive classification or public text.
- Workflow markers `reference-terminal-failure-v1` and `ideation-terminal-failure-v1` preserve old classification/activity payload semantics on replay. Keep both markers when rolling back; older binaries without the new enum names cannot safely read newly stored failures.
- Terminal AI retry flags remain internal orchestration information. Public manual retryability is computed separately under the opt-in error contract. AI activities remain max one Temporal attempt, persistence keeps its existing bounded retry policy, cancellation/terminal fencing and prepared-source cleanup stay unchanged.


## Reference source metadata snapshot (2026-10-27)

- Existing `reference-metadata.v1` activity result optionally includes `sourceMetadata` with `schemaVersion=reference-source-metadata.v1` and UTC `collectedAt`. No new activity, paid request, refresh, or backfill is introduced; canonical `reference_analysis.v3` remains unchanged.
- Backend authorization re-whitelists the snapshot after existing owner/account/admission/terminal/replay guards and persists nullable `reference_analyses.source_metadata` JSONB, separately from `result_payload`. Invalid envelope omits enrichment without failing core analysis. Apply operator SQL `ops/database/2026-10-27-reference-source-metadata.sql` before deploying the entity; the application does not apply it automatically.
- Optional nonnegative signed-64-bit `viewCount`, `likeCount`, `commentCount`, `shareCount`, `saveCount` retain real zero and omit missing/invalid values. Decimal digit strings are accepted. `viewCountSource` accepts only `playCount`, `videoPlayCount`, `videoViewCount`, `statistics.viewCount`.
- Detail returns typed optional `sourceMetadata` with source `title` (1000), `caption`/`description` (20000 each), ISO publication timestamp, author `{id,username,displayName}` (500 each), up to 50 hashtags (200 each), and up to 10 comments preserving provider order. Comments use `{selection:LATEST|PROVIDER_ORDER,limit:10,returnedCount,items}`; items contain optional id/authorUsername (500), required text (2000), optional likeCount/replyCount/publishedAt/textTruncated. Nested replies and raw provider/transport data are discarded. `truncatedFields` marks bounded source text/collections; `textTruncated` marks shortened comment text.
- Normalized snapshot max is 128 KiB UTF-8. If exceeded, remove `comments`, then `description`, `caption`, `hashtags` until bounded, marking removed fields in `truncatedFields`; retain counters/envelope. Invalid publication timestamps and JSONB-invalid optional strings (NUL or unpaired UTF-16 surrogates) are omitted; malformed required comment text skips that comment. Optional JSON fields serialize absent rather than null; collected empty comments remain distinct from missing comments.
- HTTP detail uses `ReferenceSourceMetadataResponse`; history uses `ReferenceSourceMetadataSummary` (schemaVersion, collectedAt, five counters, viewCountSource only). Source title remains separate from user title. Counts represent collection-time snapshots.
- HTTP and MCP share the service history query. `VIEW_COUNT_DESC`, `LIKE_COUNT_DESC`, `COMMENT_COUNT_DESC`, `SHARE_COUNT_DESC`, `SAVE_COUNT_DESC` filter requested metric presence and owner/platform/status/category/canonical visibility in PostgreSQL before paging; zero is included, missing is excluded. Ties use `created_at DESC NULLS LAST`, then `reference_analysis_id ASC`. Content/count predicates match; existing date sorts retain null-metadata rows.


## Source access restriction codes (2026-10-15)

Apify `error=restricted_page` is normalized before video URI extraction. An explicit `This content is age-restricted` description maps to `SOURCE_AGE_RESTRICTED`; other restricted-page responses map to `SOURCE_ACCESS_RESTRICTED`. Both are terminal and non-retryable. Raw provider error descriptions, URLs and credentials are never forwarded as user messages. Unknown causes retain generic failure behavior rather than being inferred as age restrictions.

These two codes use the existing Backend-recognized `REFERENCE_ANALYSIS_FAILURE` / `reference-analysis-error.v1` details shape with exactly `schemaVersion`, `code`, `retryable`, `referenceAnalysisId`, `sourceId`, `applicationAttempt`, `stage`. Stage is `MATERIALIZATION`; applicationAttempt is 1 or 2. No duration keys are included for these codes. This change does not redesign legacy failure shapes or their existing generic fallback.

Backend persists the bounded enum and exposes it in the unchanged `{code,message,retryable}` failure object. `message` remains static safe compatibility text; frontend-owned code resources select display copy. Both new codes have `retryable=false`. No result/metadata/prepared-source schema, activity sequence, authorization or settlement policy changes. Recognition of the new codes uses the `reference-source-restrictions-v1` Workflow version marker: histories without the marker retain the previous INTERNAL classification during replay; new histories record the marker and preserve the cause.

Deploy additive frontend schema/resources first, Backend support second, AI producer last. Older Backend code degrades new causes to `INTERNAL`; older frontend strict schemas cannot parse the new codes. Roll back the producer before removing consumers; retained persisted codes still require compatible consumers. Keep the workflow version-marker compatibility branch while corresponding histories can replay; reverting the marker blindly is not a safe rollback. No database migration is required by the checked varchar enum mapping.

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

## 과거 ProjectWorkflow 계약 (보존 자료)

아래 단계·signal·callback 설명은 과거 저장 데이터 해석용이다. 구형 실행을 재활성화하는 계약이 아니다.


## 역할 분리

- backend
  - 프로젝트 생성과 단계별 입력 API를 제공한다.
  - workflow start / signal을 보낸다.
  - `project-persistence` worker로 projection을 갱신한다.
  - 제품 프론트엔드가 사용하는 DTO surface를 제공한다.
- ai
  - 레퍼런스 영상 분석, fast pt.1 질문 생성, pt.2 대화형 기획안 생성, 산출물 생성 activity를 실행한다.
  - fallback 분석과 failure 분류를 수행한다.
  - persistence payload를 조립한다.

## 공통 도메인 언어

- `reference analysis`
- `fixed inputs`
- `slot interview`
- `plan`
- `generation outputs`

## 운영 토폴로지

- AWS `api-server`가 Temporal client와 persistence worker를 함께 실행한다.
- GPU 서버의 `bukae-ai` worker가 `project-lifecycle` queue를 소비한다.
- Backend는 `project-lifecycle`에 ProjectWorkflow worker를 등록하지 않는다. Gateway는 해당 queue로 start/signal만 라우팅하고, ProjectWorkflow poller의 단일 owner는 AI worker다.
- Backend는 Reference/Common workflow를 `reference-intelligence-lifecycle`, Project activities를 `project-persistence`, Reference/Common persistence activities를 `reference-intelligence-persistence`에서 등록한다.
- 배포 환경에서는 `APP_TEMPORAL_ENABLED=true`가 전제이며, 꺼져 있으면 backend는 fail-fast로 거절한다.

## 현재 핵심 계약

- workflow name: `ProjectWorkflow`
- workflow id: `project-{project_id}`
- workflow queue: `project-lifecycle`
- persistence queue: `project-persistence`
- `POST /planning/refresh-options`는 별도 signal이 아니라 `refresh_request` 타입의 planning message로 변환된다.
- MVP에서 `submitIntake`는 heavy planning engine을 바로 실행하지 않는다.
  - `submitIntake` 이후 AI worker는 선택된 카테고리 variant에 맞는 fast pt.1 질문 생성을 수행한다.
- planning retry용 `submitIntake` signal은 `normalizedPayload.__retryReason=planning_retry`와 `normalizedPayload.__retryAttemptId`를 포함한다.
- AI worker는 PT1/planning result와 failure persistence payload에 `attemptId`를 포함해야 한다.
- backend는 `attemptId`가 현재 planning session의 `activeAttemptId`와 다르면 stale callback으로 무시한다.
- generation callback은 `generationRequestId` 자체가 attempt fence다. 현재 `generationView.generationRequestId`와 다르면 stale callback으로 무시한다.
- benchmark analysis contract version은 `temporal.benchmark.v3`다.
  - AI worker는 Supabase Storage가 설정된 경우 benchmark 원본 영상을 project prefix에 업로드하고 storage key를 payload에 남긴다.
  - source video의 장기 식별자는 `analysisRawPayload.normalized_analysis_tabs.source.video.storage_key`, `analysisRawPayload.source_asset.storage_key`, `analysisRawPayload.benchmark_assets.source_video.storage_key`다.
  - backend는 `/benchmark-analysis` 조회 시 project prefix를 검증한 storage key만 사용해 `normalized_analysis_tabs.source.video.public_url`을 fresh signed URL로 채운다.
  - `public_url`은 응답용 signed URL이며 DB에 장기 신뢰값으로 저장하지 않는다.
  - AI worker는 `analysisRawPayload.normalized_analysis_tabs.structure.scenes[].scene_transcript`를 함께 저장한다.
  - `scene_transcript`는 실제 관찰된 음성/자막/화면 문구만 담고, 분석 요약이나 추정 멘트를 대본처럼 채우지 않는다.
  - backend는 `GET /api/v1/projects/{projectId}/benchmark-analysis/scene-transcripts`에서 최신 완료 분석의 장면별 대본을 typed DTO로 노출한다.
  - `scene-transcripts` 응답의 top-level `transcriptMode`는 AI transcript pipeline route를 전달하며, `subtitle_dominant`이면 프론트는 나레이션 기반 제작 선택을 막는다.
  - scene별 고정/반복 자막은 `overlayText`로 노출하고, 사용자 발화/본문 자막에 가까운 `onScreenText`와 분리한다.
  - 기존 `/benchmark-analysis` 응답은 무거운 transcript payload를 포함하지 않고 분석 화면용 primary surface만 유지한다.
  - 프론트 8개 카테고리는 Spring에서 서로 다른 category로 보존한다.
    - `product-promo` -> `PRODUCT_PROMOTION`
    - `information` -> `INFORMATION`
    - `review` -> `REVIEW`
    - `vlog` -> `VLOG`
    - `self-narrative` -> `SELF_NARRATIVE`
    - `challenge-meme` -> `CHALLENGE_MEME`
    - `interview-talk` -> `INTERVIEW_TALK`
    - `tutorial` -> `TUTORIAL`
  - 입력 필드 구조는 카테고리별로 늘리지 않고 공통 fixed input으로 유지한다.
  - AI worker 프롬프트 선택을 위해 intake normalized payload에는 `frontendCategoryKey`와 `categoryVariant`를 함께 담는다.
  - `planning_workspace_entered` planning message는 pt.2 detail mode 진입 기록이다.
  - `slot_answer`는 pt.1 슬롯 저장 / 경량 병합 대상으로 보고, 답변마다 blueprint / critic / repair pipeline을 실행하지 않는다.
  - pt.2의 `free_text`, `revision_note`, `refresh_request`도 heavy planning을 즉시 실행하지 않는다.
  - heavy planning은 final generation 직전 1회만 실행한다.
- intake payload는 상품 정보 외에도 공통 고정 입력을 포함한다.
  - `faceExposurePlan: string`
    - canonical value: `face-cam | part-shot | voiceover | no-face`
  - `targetDurationSec: number`
    - UI는 bucket 선택형으로 받고 backend에는 대표 초 값으로 보낸다.
  - `shootPlanned: boolean | null`
    - UI 표시/입력창 토글용 legacy nullable field다.
    - backend normalized payload, AI fact sheet, planning/generation 품질 판단의 canonical field가 아니다.
  - `shootEnvironment: string`
    - 제작 환경 / 사용 가능 소스 조건을 담는 canonical 촬영 제약이다.
  - intake UI는 `analysis -> fixed input` handoff surface여야 하며, 분석 요약 재노출 후 선택형-first로 고정 입력을 잠근다.
  - planning bridge는 이 값을 `filled_slots`와 generation context로 전달한다.
- planning response는 `canonicalSlotState`를 함께 노출한다.
  - 상품홍보 필수 슬롯: `core_subject`, `target_audience`, `hook_point`, `story_direction`, `core_message`, `target_reaction`, `proof_source`, `cta_goal`, `production_constraints`
  - supporting slot: `target_duration_sec`, `face_plan`, `shoot_environment`, `core_material`
  - `readiness_level`: `BLOCKED | INSUFFICIENT | DRAFTABLE | ACTIONABLE | HIGH_CONFIDENCE`
  - pt.1 질문 카드 surface는 `clarifyingQuestions` 또는 동등한 typed question list로 제공하며, 필요한 필드 수만큼 모두 노출할 수 있어야 한다.
  - pt.1 질문 prompt는 전체 benchmark raw payload가 아니라 benchmark compact context만 사용한다.
  - pt.1 질문 LLM이 정상 JSON을 반환했지만 target slot 일부를 누락하면 AI worker가 누락 slot만 `PRODUCT_PROMOTION_FALLBACK_QUESTIONS`로 보강한다.
    - 이 fallback은 질문 surface 복구 전용이며 readiness/slot score를 규칙으로 올리지 않는다.
    - fallback 질문은 `source=fallback`으로 식별 가능해야 한다.
    - LLM 호출 실패, timeout, 자유서술 classifier 실패는 fallback으로 숨기지 않고 activity 실패로 남긴다.
  - pt.2 projection은 `detail_gap_state`, `next_question`, `ready_to_finalize` surface를 읽을 수 있어야 한다.
  - pt.2 질문 문장은 `clarifyingQuestions[0].question`과 `assistantMessage`에 같은 의미로 노출된다.
  - pt.2 사용자 답변은 `question_text`, `raw_answer`, `slot_key`, `question_id`를 포함해 저장되어야 하며 AI worker는 이를 `pt2_context_evidence`로 `canonicalSlotState`에 반영할 수 있다.
    - LLM readiness evaluator는 `pt2_context_evidence`를 교차 슬롯 근거로 사용한다.
    - 예: `proof_source` 질문 답변의 "소파 아래 먼지"와 `core_message` 질문 답변의 "손이 닿지 않는 곳까지 관리된다"는 `hook_point`, `production_constraints` 판단에도 쓰일 수 있다.
    - `planning_readiness.can_generate_filming_guide=true`이고 `planning_readiness.blocking_slots=[]`이면 detail-gap loop는 `detail_gap_state.is_sufficient=true`, `remaining_gap_count=0`, `next_question=null`로 종료한다.
    - `weak_slots`는 optional improvement로 취급하며, MVP에서는 weak slot만 남았다는 이유로 다음 질문을 생성하지 않는다.
    - 특정 slot이 LLM score 2 이상이고 pt.2 답변이 1회 이상 있으면, selector는 blocking list에 남아 있어도 같은 slot을 반복 질문하지 않는다.
  - revise 흐름에서는 `reopened_slots`, `priority_slots`, `revision_target_slots`, `requested_values`가 포함되어 수정 요청으로 다시 열린 슬롯을 surface에서 바로 읽을 수 있다.
- generation execution context는 planning 단계의 `canonicalSlotState`를 포함할 수 있다.
- 레퍼런스 템플릿 제작 방식은 별도 durable async preparation으로 실행한다.
  - 사용자 API:
    - `POST /api/v1/projects/{projectId}/planning/reference-template/preparations`
    - `GET /api/v1/projects/{projectId}/planning/reference-template/preparations/{preparationId}`
  - POST는 `benchmarkAnalysisId`를 받을 수 있고, 생략 시 최신 완료 benchmark analysis를 사용한다.
  - backend는 `reference_template_preparations`에 `QUEUED | PREPARING | COMPLETED | FAILED` 상태와 결과 payload를 저장한다.
  - workflow signal: `requestReferenceTemplatePreparation`
    - payload: `projectId`, `preparationId`, `benchmarkAnalysisId`
  - persistence activities:
    - `fetchReferenceTemplatePreparationContext`
      - input: `projectId`, `preparationId`
      - output: `projectId`, `preparationId`, `benchmarkAnalysisId`, `benchmarkProfile`, `benchmarkDna`, `analysisRawPayload`
    - `persistReferenceTemplatePreparationResult`
      - input: `projectId`, `preparationId`, `payload`
      - payload keys: `displayFramework`, `slots`, `sourceMappings`, `generationContext`
  - backend는 AI worker 결과가 도착하기 전까지 준비 요청을 완료 처리하지 않는다.
- intake 제출은 레퍼런스 템플릿 선택 메타데이터를 보존할 수 있다.
  - `payload.selectedCreationMode=reference_template`이면 raw/normalized/fixed input payload에 `selectedCreationMode`, `selected_creation_mode`를 함께 저장한다.
  - `referenceTemplatePreparationId`와 `referenceTemplatePayload`가 함께 오면 camelCase/snake_case key를 모두 보존해 AI worker와 프론트 mapper가 같은 제출 상태를 읽을 수 있게 한다.
  - 이 흐름은 실제 `IntakeSubmission`을 만들고 project를 `PLANNING_READY` / `PLANNING`으로 전이한다.
  - 이후 슬롯 값 수정/확정은 planning message payload로 접수하며, 그 자체로 generation을 시작하지 않는다.
- generation 요청은 제작 방식 컨텍스트를 추가로 전달할 수 있다.
  - 사용자 API request body optional fields:
    - `selectedCreationMode`: `standard | reference_template`
    - `benchmarkAnalysisId`
    - `referenceTemplatePreparationId`
    - `referenceTemplatePayload`
  - `selectedCreationMode=reference_template`이면 완료된 `referenceTemplatePreparationId`가 필요하다.
  - `referenceTemplatePayload`는 backend에서 64KB 이하로 제한하며, 사용자가 최종 화면에서 편집한 슬롯/입력 상태를 담는다.
  - workflow generation signal과 generation execution context는 같은 필드를 포함한다.
  - 기존 요청에서 위 필드를 생략하면 `standard`로 처리되어 기존 generation behavior를 유지한다.
- generation 결과 surface는 `revision_hints`를 함께 담아 scene/script 재작성 포커스를 추적할 수 있어야 한다.

## Reference analysis single-call pivot 계약

- Reference 활동 이름과 queue는 `fetchReferenceMetadata` → `analyzeIndividualReference`, `reference-intelligence-analysis`를 유지한다. Backend lifecycle/persistence queue는 각각 `reference-intelligence-lifecycle`/`reference-intelligence-persistence`다.
- Individual AI canonical result는 closed `reference_analysis.v2`이며 top-level `schemaVersion`, `videoSummary`, `transcriptSegments`, `scenes`, `frameworkStages`, `overallStyle`, `exportPrompt`만 허용한다. Scene/stage/transcript linkage는 Backend가 repair 없이 검증하고, `overallStyle`은 정확히 `{summary,visualTone,editingRhythm,captionStrategy,soundStrategy,emotionalArc}` six-string object다. Seven-array `StyleCategories`는 `frameworkStages[].style`에서만 허용한다.
- Backend persistence payload는 `reference-analysis-persist.v2`다. AI activity private wrapper는 `reference-analysis-activity-result.v2`이고 `privateThumbnail.thumbnailStorageKey`는 owner/prefix 검증 후 side metadata로만 저장한다. Raw key는 canonical/persist/public DTO에 포함하지 않는다.
- Public base response는 HTTP 200의 `reference-analysis-response.v2`이며 `thumbnailUrl` 없이 `schemaVersion`, identity/source fields, `status`, structured `failure`, `result`, `createdAt`, `updatedAt`를 제공한다. Lifecycle literal은 `QUEUED | METADATA_PENDING | ANALYZING | PERSISTING | COMPLETED | FAILED | EXPIRED`이고 `QUEUED`/`METADATA_PENDING` durationSec는 null, `ANALYZING`/`PERSISTING`/`COMPLETED`는 known positive, `FAILED`/`EXPIRED`는 known positive 또는 null이다. `COMPLETED` 외 status의 result는 `null`이다.
- Stored completed V1 row는 immutable/no-resettle이며 detail에서 `FAILED` + `REFERENCE_ANALYSIS_VERSION_UNSUPPORTED` + `result:null`로 투영된다. 이 row는 ordinary/combined/completed-only history, guide/report/PDF/player에서 제외하고 public audit surface를 제공하지 않는다. `LEGACY_V1_UNAVAILABLE`와 `REFERENCE_ANALYSIS_V2_UNAVAILABLE`는 금지 alias다.
- `sourceUrl`, `platform`, `platformVideoId`는 source identity/truth만 의미한다. V2 envelope에는 official embed URL이 없으며, client embed는 best-effort capability다. iframe/runtime failure는 embed unavailable만 표시하고 valid result/report는 유지한다.
- AI failure transport는 `REFERENCE_ANALYSIS_FAILURE`와 exact `reference-analysis-error.v1` details를 사용한다. `PROVIDER_RATE_LIMITED`는 Gemini HTTP 429만, `SOURCE_UNAVAILABLE`은 실제 source/materialization만, 나머지 timeout/HTTP/validation/auth/malformed는 `INTERNAL`이다. AI whole-call/application attempt는 최대 2회이고 Backend Temporal attempt와 별개다.
- Existing AI internal `reference_template.v1` mapping은 frameworkStages와 linked canonical scene 순서를 유지하고 `sceneId=canonical scene.id`, 1-based `sceneNumber`, Locale.ROOT 3-decimal `timeRange`, listed transcript IDs의 nonblank text ASCII-space join `subtitle`, empty `spokenTranscript`, `scriptSource=subtitle`, default unknown transition, empty `slotIds`/`fixedOverlayNote`를 사용한다. generationContext는 frozen exact key set의 deterministic minified JSON이며 UTF-8 12,000 byte 초과/invalid mapping은 `REFERENCE_TEMPLATE_INVALID`로 fail-closed한다. V1 payload는 guide admission에서 `REFERENCE_ANALYSIS_VERSION_UNSUPPORTED`로 거부한다.
- Cutover는 Backend V2 deploy with new Reference dispatch blocked → Frontend V2 deploy while blocked → Task Owner five-fixture gate → atomic AI V2 + dispatch enablement 순서이며 rollback은 blocked로 돌아가고 V1을 재활성화하지 않는다.

### Reference plan admission

- 개인 분석은 account advisory lock 아래 Beta 진행 슬롯 또는 Pro 권한으로 접수한다. 성공·실패 callback은 저장된 작업의 terminal 상태를 확인하고 결과와 이용 상태를 같은 트랜잭션에서 반영한다.
- 크레딧 예약/정산/복구와 `RECOVERY_DEFERRED` 응답은 제거했다. AI 분석 입력·결과 스키마는 유지한다.

## 폐기된 Direct Reference guide

- guide 전용 admission/service/recovery/event 및 reference-analysis 기반 context 조립 분기는 제거됐다. 일반 generation의 signal/DTO/activity와 template preparation은 유지한다.
- `reference_guide_generation_operations`의 Java 매핑과 `GenerationRequest.referenceAnalysisId` Java 멤버를 제거했으며, 물리 DB 테이블·컬럼·과거 값은 변경하지 않는다.

## benchmark failure callback 계약

- Temporal `recordProjectFailure` activity는 `{projectId, payload:{...}}` 중첩 envelope를 허용하고 ISO offset timestamp를 application-local `LocalDateTime`으로 정규화한다.
- `failureCategory`, `source`, `errorCode`, signal/operation/stage 같은 machine field는 영속 컬럼 한도 안으로 bounded canonicalize한다. 원문 exception JSON/trace는 사용자 surface에 저장하지 않는다.
- benchmark payload는 `benchmarkSubmissionId`를 정본으로 포함하며, backend는 `account advisory lock → project FOR UPDATE → benchmark submission FOR UPDATE` 순서로 해당 project에 속한 row만 잠근다. 누락된 ID는 기존 caller 호환을 위해 `ANALYZING` 후보가 정확히 하나일 때만 보완하고, 0개/복수 후보는 fail-closed한다.
- callback receipt key는 `project_failure:v2`와 project/source/category/error/benchmarkSubmissionId를 포함한다. 동일 key 재전달은 `NOOP_DUPLICATE` acknowledgement로 끝나며 event·telemetry·이용 완료 처리를 중복 생성하지 않는다.
- benchmark acknowledgement는 `{status, projectId, benchmarkSubmissionId, projectStatus, submissionStatus}` 구조다. benchmarkSubmissionId에는 benchmark ID만 담고 generation/planning failure에서는 null이다. 상태는 `APPLIED`, `NOOP_DUPLICATE`, `NOOP_TERMINAL`이며 그 밖의 값은 fail-closed한다.
- 실패한 작업은 `plan_operations`의 동일 작업을 실패 처리하고 project/submission FAILED projection과 함께 commit한다. 실제 DB 오류는 재시도 가능한 실패로 남긴다.

## 수정 시 같이 볼 곳

- ai 저장소의 같은 이름 문서
- `docs/architecture/workflow-lifecycle.md`
- `docs/index.md`
- gateway 및 DTO 구현

## Common reference analysis execution boundary

- Legacy Common creation, legacy AI/persistence activities, and the `POST /api/v1/history/common` write route are retired. Existing database rows, tables, constraints, and history/detail read projections remain available; no old result conversion or renderer is introduced.
- `CommonReferenceAnalysisWorkflow` and its common dispatch/persistence boundary are ideation-only. They accept only the stored `reference-ideation.v1` marker and reject legacy requests before DB status marking, lease claiming, or AI invocation.
- Reference ideation uses `analyzeReferenceIdeation` with `reference-ideation-input.v1` → `reference-ideation-activity-result.v1` → `reference-ideation.v1`; persistence is owner/workflow/run/request-hash fenced and emits no credit event.
- Dispatch requires both `APP_TEMPORAL_ENABLED=true` and `APP_TEMPORAL_REFERENCE_IDEATION_ENABLED=true` (default false).

## Reference ideation V1

- Prompt/PDF는 `POST /api/v1/reference-ideations/{commonAnalysisId}/artifacts/use`에서 소유권·완료·Pro 또는 지속 권한을 검사하고 이용을 기록한다. 응답의 `promptAvailable`/`reportAvailable`을 사용하며 조립·PDF 렌더링은 Frontend에서 수행한다. [artifact 이용 API](../api/reference-ideation-artifact-use.md)를 참조한다.
- Isolated public routes are `POST /api/v1/reference-ideations`, `GET /api/v1/reference-ideations/{referenceIdeationId}`, and paginated `GET /api/v1/reference-ideations?limit=20&offset=0`. POST accepts exactly two ordered `{sourceId,referenceAnalysisId}` selections and a required ASCII `Idempotency-Key`, then returns `202`.
- Only owned, completed `reference_analysis.v3` rows with a canonical `videoSummary` may be selected. Backend stores the durable `reference-ideation.v1` marker and ordered lineage. Legacy Common detail routes never render this result.
- Combined `GET /api/v1/history` includes both legacy Common V3 and reference ideation rows using the existing `COMMON` item shape. Only ideation items carry `common.contractVersion: "reference-ideation.v1"`; legacy items omit this key. Consumers route the existing `commonAnalysisId` to the ideation detail endpoint when this marker is present. Data/count filters remain aligned, and ideation lineage resolves the selected reference ID as well as its source and owner. The shared example is `api-server/src/test/resources/contracts/combined-history-ideation-v1/response.json`; existing immutable bundles are unchanged. Deploy the compatible frontend parser before enabling these backend list responses; roll back backend inclusion first.
- The workflow reuses `CommonReferenceAnalysisWorkflow`, lifecycle queue `reference-intelligence-lifecycle`, persistence queue `reference-intelligence-persistence`, and AI queue `reference-intelligence-analysis`. Its AI activity is exactly `analyzeReferenceIdeation`, with `reference-ideation-input.v1` input and `reference-ideation-activity-result.v1` envelope. The nested result is `reference-ideation.v1`: two ordered `TOPIC_STYLE_TRANSFER` ideas, one `FRAMEWORK_APPLICATION`, then one `FORMAT_CREATION`.
- The AI application attempt is limited to one; persistence is idempotent and fenced by owner, workflow ID, Temporal run ID, request hash, row locks, and the ideation marker. No credit event is emitted.
- Dispatch requires both `APP_TEMPORAL_ENABLED=true` and `APP_TEMPORAL_REFERENCE_IDEATION_ENABLED=true`; the ideation flag defaults false. Backend fixture bundle digests are internal `1a3fa92bfb8d7710a3308b4e10ff531bbf725aed9ab09586876f194add6117d4` and public `8fb5391ae561baff37525f28a3be872207782cae7918513adc99b8848e8822f1` (unlimited plan revision).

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
