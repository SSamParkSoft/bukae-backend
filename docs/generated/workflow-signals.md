# Workflow Signals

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
- callback receipt idempotency key는 `project_failure:v2` namespace를 사용한다. 이미 있으면 `{status: "NOOP_DUPLICATE", projectId, benchmarkSubmissionId, projectStatus, submissionStatus, creditStatus, releasedAmount}` acknowledgement만 반환해 refund/event/telemetry를 재생성하지 않는다.
- 신규 적용 acknowledgement는 `status: "APPLIED"`; 중복/이미 종료된 benchmark callback만 `NOOP_DUPLICATE`/`NOOP_TERMINAL`을 반환한다. 그 밖의 benchmark `NOOP_*` 또는 알 수 없는 status는 fail-closed한다. creditStatus는 `RELEASED`/`ABSENT`/`ALREADY_SETTLED`이며 `releasedAmount`는 실제 해제액이다. benchmarkSubmissionId는 benchmark ID만 담고 generation/planning에는 null이다.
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

## Direct Reference guide generation

- route: `POST /api/v1/reference-analyses/{referenceAnalysisId}/guide-generations`
- required header/body: nonempty ASCII `Idempotency-Key`, `{outputProfile:"SHOOTING_GUIDE_SCRIPT_V1"}`
- existing `ProjectWorkflow` signal: `generationMode=single`, `variantCount=1`, `selectedCreationMode=reference_template`, `benchmarkAnalysisId=null`, `referenceTemplatePreparationId=null`, `referenceTemplatePayload=<reference_template.v1>`
- lifecycle: `QUEUED | PREPARING | GENERATING_GUIDE | GENERATING_SCRIPT | REVIEWING | COMPLETED | FAILED | CANCELLED`
- the Backend creates hidden internal Project/BriefVersion and starts `START_PROJECT` before creating the GenerationRequest, credit fence, and `REQUEST_GENERATION` outbox. Recovery scans ordered `WORKFLOW_STARTED` rows and preserves the bounded `START_RECOVERY_REQUIRED` invariant.
- this route uses the existing `project-lifecycle` and AI renderer path; it introduces no AI production contract.

`POST /planning/refresh-options`는 별도 workflow signal이 아니라 `refresh_request` 타입의 planning message로 변환되어 전달된다.

gateway 구현과 ai 저장소의 workflow spec을 함께 참고한다.

## Common reference analysis

- workflow: `CommonReferenceAnalysisWorkflow`
- lifecycle queue: `reference-intelligence-lifecycle`
- persistence queue: `reference-intelligence-persistence`
- AI activity queue: `reference-intelligence-analysis`
- input: `reference-common-analysis.v4` closed final leaves `{referenceAnalysisId, sourceId, source, result: reference_analysis.v3}` plus `workflowId`/`runId`; AI activity return: exact `common-reference-analysis-activity-result.v3` envelope containing raw result `reference-common.v3`; Backend strictly unwraps that envelope after its immutable Temporal version marker, then puts only nested raw result in `common-reference-analysis-persist.v3`; activity acknowledgement: `common-reference-analysis-activity-result.v3`
- Common admission and dispatch claiming require `APP_TEMPORAL_COMMON_REFERENCE_V3_ENABLED=true`; it defaults closed through the DB contract migration and individual canary.

## Individual reference analysis V2

- public envelope: HTTP 200 `reference-analysis-response.v2`; nested accepted result: closed `reference_analysis.v2`.
- lifecycle: `QUEUED | METADATA_PENDING | ANALYZING | PERSISTING | COMPLETED | FAILED | EXPIRED`; no `RUNNING` literal.
- duration: `QUEUED`/`METADATA_PENDING` null, `ANALYZING`/`PERSISTING`/`COMPLETED` known positive, `FAILED`/`EXPIRED` known positive or null. Unknown `ANALYZING`/`PERSISTING` duration is rejected/not admitted.
- stored completed V1 projects to `FAILED` with `REFERENCE_ANALYSIS_VERSION_UNSUPPORTED`, null result, and is omitted from ordinary/combined/completed-only history and guide/report/PDF/player surfaces.

### Exact recovery controls

- `persistReferenceAnalysisResult` may return `RECOVERY_DEFERRED` with `creditStatus=RESERVED` for the exact recovery target; the pipeline remains `PERSISTING` and does not emit a failure callback or release event.
- Recovery consumes one durable reservation claim only after matching the target reference/event IDs, owner/source IDs, `reference_analysis.v2` result digest, and persistence acknowledgement. A mismatch produces a hard stop (`P007`/`REVIEW_REQUIRED`); no broad scan, provider call, recharge, or duplicate settlement is allowed.
