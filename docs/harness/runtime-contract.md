# Runtime Contract

## 문서 목적

- backend가 제품 프론트엔드와 내부 검증에 대해 어떤 API, projection, artifact contract를 제공해야 하는지 정의한다.

## 검증 대상

- project lifecycle API
- planning projection API
- brief approval / revision API
- generation API
- failure surface API

## runtime boundary

- write path
  - controller -> service -> workflow signal
- read path
  - projection / response DTO
- UI surface
  - 제품 프론트엔드가 backend API와 projection DTO를 읽는다.

## contract ownership

- project runtime의 canonical contract는 backend endpoint와 workflow state를 기준으로 한다.
- frontend 문서의 `/analyze`, `/ai-planning`, `/shooting-guide/{analysisId}` 같은 예시는 화면 요구를 설명하는 참고안이며, runtime 하네스의 canonical endpoint가 아니다.
- frontend가 요구한 JSON shape는 확정 DTO가 아니라 normalized view 후보로 취급한다.
- backend는 기존 projectId 중심 흐름을 유지하면서, frontend가 raw payload를 직접 파지 않도록 response DTO surface를 점진적으로 typed / normalized 하게 만든다.
- `analysisId`가 필요한 화면 맥락은 현재 `benchmarkAnalysisId`를 보조 식별자로 노출하되, lifecycle 라우팅은 `projectId`를 기준으로 검증한다.

## 단계별 contract

### 1. URL 입력 및 멀티모달 분석

- API
  - `POST /projects`
  - `POST /projects/{id}/benchmark`
  - `GET /projects/{id}/benchmark-analysis`
- observable
  - `BenchmarkAnalysisResponse`
  - `projectStatus`
  - `currentStep`
- DTO surface target
  - top-level summary는 유지한다.
  - frontend 카드가 직접 읽는 normalized analysis sections를 추가한다.
    - `thumbnail`
    - `hook`
    - `structure`
  - `analysisRawPayload`는 fallback / debug 용도로 남기며, UI primary source로 쓰지 않는다.

### 2. 고정 입력 수집

- API
  - `POST /projects/{id}/intake`
- observable
  - `IntakeResponse`
  - `ProjectDetailResponse.category`
- DTO surface target
  - intake는 단일 API에서 category와 고정 입력 5개를 함께 받는다.
  - 현재 프리세팅 입력 축은 `category`, `faceExposurePlan`, `targetDurationSec`, `shootPlanned`/`shootEnvironment`, `coreMaterial`이다.
  - `shootPlanned`는 저장되는 UI helper 필드다.
  - planning / generation의 실제 제작 제약은 `shootEnvironment`를 기준으로 해석한다.
  - `coreMaterial`은 단순 메모가 아니라 상품 정보, 보유 소스, 촬영 장면, 근거 텍스트를 함께 담는 자유서술 seed다.
  - backend는 `coreMaterial`을 해석하지 않고 raw fixed input / source constraint로 저장한다.
  - 상품홍보 MVP의 자유서술 선분류는 `bukae-ai`의 `pt1_text_field_classifier_prompt` LLM 호출만 담당한다.
  - AI 분류 결과는 `source_prefill`로 정규화되어 `canonicalSlotState`와 planning artifacts에 노출되고, planning / generation fallback context로 사용된다.
  - 분류 실패 시 규칙 기반 분류 fallback을 사용하지 않고 부족 슬롯 질문으로 회수한다.

### 3. 슬롯 인터뷰

- API
  - `GET /projects/{id}/planning`
  - `POST /projects/{id}/planning/messages`
  - `POST /projects/{id}/planning/refresh-options`
- observable
  - `PlanningResponse.candidateAngles`
  - `PlanningResponse.decisionCards`
  - `PlanningResponse.clarifyingQuestions`
  - `PlanningResponse.readyForApproval`
- DTO surface target
  - 제품 프론트엔드의 pt.1은 질문 카드형 인터뷰 캔버스여야 한다.
  - 프론트 8개 카테고리는 Spring에서 각각 다른 category로 보존하고, AI worker가 category별 fast question profile을 선택한다.
  - pt.1 질문 생성은 LLM 기반 fast PT1 engine이 수행한다.
  - LLM 호출 실패, timeout, invalid JSON은 낮은 품질 fallback으로 숨기지 않고 planning activity 실패로 남긴다.
  - 단, LLM이 정상 JSON을 반환했지만 target slot 일부를 누락하면 AI worker가 누락 slot만 `source=fallback` 질문으로 보강할 수 있다.
  - 이 fallback은 질문 surface 복구 전용이며 readiness/slot score를 규칙으로 올리지 않는다.
  - 사용자 자유서술 분류도 LLM-only이며, 실패 시 planning activity를 실패 처리한다.
  - pt.1에서는 후보 기획안 생성, blueprint 생성, critic bundle, repair loop를 실행하지 않는다.
  - pt.1에서 backend는 현재 부족 슬롯/필드에 해당하는 질문 batch를 안정적으로 surface 할 수 있어야 한다.
  - 질문 카드가 아직 준비되지 않았으면 frontend는 질문 대기 문구 카드를 노출하지 않고, 로고 인디케이터만 표시하며 다음 단계 진입을 막아야 한다.
  - `clarifyingQuestions`는 Map 기반 payload를 유지하더라도 typed question contract를 만족해야 한다.
  - 필수 question field
    - `questionId`
    - `slotKey`
    - `title`
    - `referenceInsight`
    - `question`
    - `options`
    - `allowCustom`
    - `required`
    - `reasonWhyAsked`
  - 상품홍보 슬롯은 `core_subject`, `target_audience`, `hook_point`, `story_direction`, `core_message`, `target_reaction`, `proof_source`, `cta_goal`, `production_constraints`를 기준으로 검증한다.
  - 선택형 답변은 기존 `planning/messages` 경로로 보내며 `messageType=slot_answer`, `payload.answer_source=planning_pt1`를 사용한다.
  - slot answer payload는 `question_id`, `slot_key`, `selected_option_id`, `selected_option_label`, `selected_option_value`, 선택적으로 `custom_value`를 포함한다.
  - AI runtime은 `messageType=slot_answer`이고 `payload.answer_source=planning_pt1`인 메시지만 pt.1 slot answer로 흡수해야 한다.
  - pt.1의 `다음 단계` 활성화는 현재 화면에 내려온 PT1 질문이 모두 답변됐는지를 기준으로 한다.
  - `canonicalSlotState.readiness_level`은 상태 표시와 방어적 fallback 판단에만 사용한다.
  - `slot_answer`는 pt.1 슬롯 저장 / 경량 병합만 수행하고, 답변마다 heavy planning pipeline을 실행하지 않는다.
  - pt.2 진입은 `messageType=planning_workspace_entered` planning message로 기록한다.
  - `planning_workspace_entered`는 detail interview mode 진입 기록이며 heavy planning 시작 트리거가 아니다.
  - transcript에는 `planning_summary`, `candidate_angles`, `system_summary`, `refresh_request`, `planning_workspace_entered` 같은 control message가 노출되면 안 된다.

### 4. 기획안 승인 / 보정

- API
  - `GET /projects/{id}/briefs`
  - `POST /projects/{id}/briefs/{briefVersionId}/approve`
  - `POST /projects/{id}/briefs/{briefVersionId}/revise`

### 5. 산출물 생성

- API
  - `POST /projects/{id}/generations`
  - `GET /projects/{id}/generations/{generationRequestId}`
  - `GET /projects/{id}/generations/{generationRequestId}/artifacts/{artifactType}`
- DTO surface target
  - `guidePreview` / artifacts는 유지한다.
  - 현재 scene card preview의 primary surface는 `guidePreview.scenes[]`다.
  - `GenerationResponse.scenes[]` 같은 top-level typed scene DTO는 현재 계약에 추가하지 않는다.
  - scene card field는 AI guide payload의 raw snake_case key를 기준으로 한다.
    - `scene_no`
    - `title`
    - `visual`
    - `shot_type`
    - `duration_sec`
    - `narration`
    - `caption`
    - `props`
    - `checklist`
  - 더 강한 typed scene DTO가 필요해지면 frontend mapper와 backward compatibility window를 포함한 별도 API migration으로 진행한다.

## 현재 구현 주의점

- generation direct edit API는 없고 revision + regenerate 경로가 표준이다.
- planning 응답은 새 문서 용어보다 현재 DTO 필드명을 유지하고 있다.
- frontend DTO alignment는 endpoint 교체가 아니라 response/request surface 보강으로 진행한다.
- worker callback은 `project_runtime_callback_receipts.idempotency_key` unique ledger로 먼저 수신 처리한 뒤 side effect를 수행한다.
- 현재 callback idempotency key는 worker가 별도 key를 보내지 않아도 Spring이 project id, submission/session/request id, 상태, canonical JSON checksum으로 파생한다.
- generation failure callback에 `generationRequestId`가 포함된 경우 Spring은 반드시 해당 project의 request만 대상으로 삼으며, 찾지 못하면 최신 generation request로 대체하지 않는다.

## startup / infrastructure boundary

- backend startup은 project API, auth, database, Temporal gateway, project persistence worker를 기준으로 검증한다.
- AI 분석/기획/생성 실행은 `bukae-ai` Temporal worker가 담당한다.
- retired commerce startup cache, AliExpress category vector cache, Spring Gemini client warmup은 active runtime contract에 포함하지 않는다.
