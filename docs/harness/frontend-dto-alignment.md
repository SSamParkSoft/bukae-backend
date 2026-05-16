# Frontend DTO Alignment

Status: reference
Owner: `bukae-backend`
Follow-up plan: `docs/plans/completed/2026-04-21-frontend-dto-alignment-followup.md`

## 현재 역할

이 문서는 프론트 요구사항과 backend canonical API 사이의 DTO alignment 기준표다.  
미완료 체크리스트는 직접 실행 계획으로 취급하지 않고, 위 follow-up plan에서 우선순위를 관리한다.

## 문서 목적

- frontend가 공유한 화면 요구사항을 backend project runtime DTO에 반영할 작업 목록으로 관리한다.
- endpoint와 workflow는 backend project system을 canonical source로 유지한다.
- frontend JSON 예시는 확정 DTO가 아니라 UI가 필요로 하는 field 후보로 해석한다.

## 적용 원칙

- `projectId` 중심 workflow를 유지한다.
- `benchmarkAnalysisId`는 분석 보조 식별자로 사용하고, `/analysis/{analysisId}` 형태를 canonical endpoint로 승격하지 않는다.
- 새 화면 field는 기존 response를 폐기하지 않고 normalized view surface로 추가한다.
- raw payload는 fallback / debug 용도로 남기되, frontend primary rendering source로 쓰지 않는다.
- category는 frontend 8개 카테고리 key를 Spring category로 각각 보존한다.
- shooting yes/no 질문은 UI primary field가 아니며, `shootEnvironment`를 촬영 / 제작 조건의 기준값으로 본다.

## 현재 UI 기준 메모

- 제품 프론트엔드는 로그인/JWT 상태에 따라 Google 로그인 또는 프로젝트 생성을 노출한다.
- benchmark 시작 화면은 URL 단일 입력을 받는다.
- 분석 화면은 normalized section이 준비되면 탭/섹션 결과를, 아니면 loading skeleton을 노출한다.
- intake 화면은 `category`, `faceExposurePlan`, `targetDurationSec`, `shootPlanned`, `shootEnvironment`, `coreMaterial`을 하나의 intake submit으로 수집한다.
- `shootPlanned`는 UI 토글이면서 backend 저장 필드다.
- `coreMaterial`은 상품 정보, 보유 소스, 촬영 가능 장면, 근거 메모를 담는 자유서술 seed다.
- Spring/backend는 `coreMaterial`을 상품명/타겟/CTA 등으로 선분류하지 않는다.
- 자유서술 선분류는 `bukae-ai`의 LLM classifier가 `source_prefill`로 생성하고, backend는 projection / execution context로 전달한다.
- planning 화면은 pt.1과 pt.2를 상태 기반으로 나눠 렌더링한다.
  - pt.1: 부족 슬롯 질문 카드 캔버스
  - pt.2: 채팅형 워크스페이스 + 브리프 검토
- pt.1 질문이 아직 준비되지 않은 동안에는 텍스트형 대기 카드 대신 큰 `bukae.svg` 로고 인디케이터를 보여준다.
- pt.2 채팅은 avatar와 스크롤 가능한 thread를 사용한다.

## Backend Endpoint Mapping

| Frontend memo | Backend canonical |
| --- | --- |
| `POST /analyze` | `POST /api/v1/projects`, then `POST /api/v1/projects/{projectId}/benchmark` |
| `GET /analysis/{analysisId}` | `GET /api/v1/projects/{projectId}/benchmark-analysis` |
| `POST /planning-setup` | `POST /api/v1/projects/{projectId}/intake` |
| `POST /ai-planning` | `GET /api/v1/projects/{projectId}/planning` plus `POST /api/v1/projects/{projectId}/planning/messages` |
| `POST /ai-planning/follow-up` | `POST /api/v1/projects/{projectId}/planning/messages`, or future `planning/answers` facade |
| `GET /shooting-guide/{analysisId}` | `POST /api/v1/projects/{projectId}/generations`, then `GET /api/v1/projects/{projectId}/generations/{generationRequestId}` |

## Work Checklist

### Deferred post-MVP

- Benchmark analysis normalized response
  - Add frontend-readable sections to `BenchmarkAnalysisResponse`.
  - Candidate sections: `thumbnail`, `hook`, `structure`.
  - Keep summary fields and `analysisRawPayload` for compatibility.
- Benchmark raw payload mapper
  - Build mapper from `benchmarkProfile`, `benchmarkDna`, `riskReport`, `analysisRawPayload` into normalized sections.
  - Use stable fallback values when AI payload is incomplete.

### Completed / Current MVP

- [x] Category enum alignment
  - 프론트 8개 카테고리는 Spring에서 각각 다른 category로 저장한다.
  - `product-promo`, `information`, `review`, `vlog`, `self-narrative`, `challenge-meme`, `interview-talk`, `tutorial`을 받는다.
  - `frontendCategoryKey`와 `categoryVariant`를 normalized payload에 함께 남겨 AI prompt bundle 선택에 사용한다.
- [x] Analysis UI data source update
  - Prefer normalized analysis sections.
  - Fall back to legacy summary and raw payload only when normalized section is missing.
- [x] Intake request DTO extension
  - `SubmitIntakeRequest`는 category + payload 단일 submit 구조를 사용한다.
  - payload는 `categoryCustom`, `faceExposureCustom`, `coreMaterial`, `shootPlanned`, `shootEnvironment`를 포함한다.
- [x] Shooting field policy
  - `shootPlanned`는 backend 저장 필드로 유지한다.
  - `shootEnvironment`는 planning / generation의 주요 촬영 제약으로 사용한다.
- [x] Intake UI ordering
  - Current UI keeps category, face exposure, target duration, shoot planned, shoot environment, and core material first.
  - Platform and idea seed are not on the current intake screen.
- [x] Planning seed normalization
  - Current intake keeps fixed inputs separate from later planning seed.
  - `coreMaterial` is stored as raw fixed input and source constraint.
  - AI-derived `source_prefill` is the only canonical prefill surface for interpreted product facts / slots.
- [x] Intake normalized payload
  - Stable `fixed_inputs` and `core_material` surfaces exist in normalized payload / execution context.
  - Planning and generation consume interpreted product facts through AI `source_prefill`, not backend heuristic reinterpretation.
- [x] Planning question typed contract
  - Type or enforce question fields: `questionId`, `slotKey`, `title`, `referenceInsight`, `question`, `options`, `allowCustom`.
  - Continue supporting Map payload until DTO migration is complete.
- [x] Planning pt.1 question canvas
  - Render the current PT1 `clarifyingQuestions` batch for the missing slots/fields without assuming a fixed 4/6 card cap.
  - Each card should include `referenceInsight` and selectable options.
  - `candidateAngles` must not remain the primary UI surface for pt.1.
- [x] PT1 slot contract
  - Product-promotion uses canonical slots: `core_subject`, `target_audience`, `hook_point`, `story_direction`, `core_message`, `target_reaction`, `proof_source`, `cta_goal`, `production_constraints`.
  - Category-specific question copy and priority are documented in product docs and generated by AI, not frontend.
- [x] Category question option matrix
  - Product-promotion MVP question options live in AI/product contract, not frontend-only memo logic.
  - Additional categories remain future work.
- [x] Reference insight surface
  - Include analysis-derived insight for each planning question.
  - Candidate sources: `hook.openingType`, `hook.firstSentence`, `hook.emotionTrigger`, `structure.storyStructure`, `structure.ctaStrategy`.
- [x] Planning answer submission
  - Decide whether to keep `planning/messages` only or add `planning/answers`.
  - If keeping messages, standardize `messageType: slot_answer`.
- [x] PT.1 -> PT.2 workspace transition
  - Disable next step while no questions are available.
  - Gate next step with `canonicalSlotState` readiness, not a raw click count only.
  - Persist workspace entry with `messageType: planning_workspace_entered`.
  - Hide planning control messages from pt.2 transcript.
- [x] Follow-up branch
  - Model insufficiency with `canonicalSlotState.missing_slots` and `clarifyingQuestions`.
  - Allow repeated follow-up until enough slots are filled.
- [x] Generation scene DTO
  - Current `GenerationResponse` has no top-level typed `scenes[]`.
  - Scene preview lives in `guidePreview.scenes[]` and remains the primary public preview surface.
  - Artifact endpoints remain the raw guide/script source of truth.
- [x] Scene card field contract
  - Current scene cards use raw guide snake_case fields: `scene_no`, `title`, `visual`, `shot_type`, `duration_sec`, `narration`, `caption`, `props`, `checklist`.
  - Do not assume camelCase scene fields unless a future API migration adds an explicit top-level typed scene DTO.
- [x] Guide UI data source update
  - Current guide UI should keep reading `guidePreview.scenes[]`, `guidePreview` preview data, and artifact endpoints.
  - If typed top-level scenes are introduced later, document the promotion path from `guidePreview.scenes[]` to the new primary surface with a compatibility window.
- [x] Contract docs update
  - Keep `docs/harness/runtime-contract.md`, `docs/product/fixed-input-schema.md`, and `docs/product/planning-flow.md` aligned.
- [x] Swagger / API docs
  - Current category keys, normalized analysis sections, planning question shape, and `guidePreview.scenes[]` scene policy are documented.
- [x] Backend tests
  - Tests cover current category keys, analysis mapper, intake normalization, planning question shape, and `guidePreview.scenes[]` pass-through/exposure.
- [x] Static harness retired
  - Spring `static/agent-test*` pages and the Playwright `ui:smoke` harness were removed after the product frontend became the primary surface.
  - Frontend DTO alignment now relies on backend contract checks, API tests, and the separate product frontend test suite.
- [x] Frontend collaboration table
  - Maintain a mapping table: frontend field -> backend endpoint -> backend DTO -> UI usage.
- [x] Category payload check
  - Ensure current category keys render with `frontendCategoryKey`, `categoryVariant`, and unified fixed inputs.

## Priority

- high
  - category enum policy
  - normalized analysis sections
  - intake DTO and planning seed normalization
  - typed planning question contract
- medium
  - planning answer submission facade
  - future top-level generation scene DTO migration, if frontend needs camelCase typed scenes
- low
  - optional facade endpoints that mirror frontend memo names
  - cleanup of legacy field names after migration
