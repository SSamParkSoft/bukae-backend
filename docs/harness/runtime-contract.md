# Runtime Contract

## 문서 목적

- backend가 하네스에 대해 어떤 API, projection, artifact contract를 제공해야 하는지 정의한다.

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
- test surface
  - `agent-test-*` 정적 페이지

## contract ownership

- project runtime의 canonical contract는 backend endpoint와 workflow state를 기준으로 한다.
- frontend 문서의 `/analyze`, `/ai-planning`, `/shooting-guide/{analysisId}` 같은 예시는 화면 요구를 설명하는 참고안이며, runtime 하네스의 canonical endpoint가 아니다.
- frontend가 요구한 JSON shape는 확정 DTO가 아니라 normalized view 후보로 취급한다.
- 하네스는 기존 projectId 중심 흐름을 유지하면서, frontend가 raw payload를 직접 파지 않도록 response DTO surface를 점진적으로 typed / normalized 하게 만든다.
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
  - `POST /projects/{id}/category`
  - `POST /projects/{id}/intake`
- observable
  - `IntakeResponse`
  - `ProjectDetailResponse.category`
- DTO surface target
  - category enum은 frontend 문서의 사용자 카테고리를 수용하도록 확장하거나 alias map을 공식화한다.
  - `shootPlanned`는 legacy nullable field로 유지할 수 있지만, UI와 planning 품질 기준은 `shootEnvironment`를 중심으로 한다.
  - 현재 intake 화면은 `coreMaterial`만 직접 받고, 나머지 planning seed는 pt.1 질문 카드와 pt.2 대화에서 수집한다.
  - intake UI에서는 `shootPlanned=true`일 때 `shootEnvironment`를 조건부 필드로 함께 받아야 한다.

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
  - `agent-test-chat`의 pt.1은 질문 카드형 인터뷰 캔버스여야 한다.
  - pt.1에서 backend는 부족 슬롯 중 우선순위가 높은 최대 4개 질문을 안정적으로 surface 해야 한다.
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
  - 표준 슬롯은 `hook_point`, `story_direction`, `core_message`, `target_reaction`, `cta_goal`을 기준으로 검증한다.
  - 선택형 답변은 기존 `planning/messages` 경로로 보낼 수 있으며, 필요 시 `slot_answer` message type 또는 `planning/answers` facade를 추가한다.
  - pt.1의 `다음 단계` 활성화는 단순 버튼 클릭이 아니라 `canonicalSlotState` 기반 슬롯 충족도 판정으로 연결돼야 한다.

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
  - scene card UI가 안정적으로 읽을 수 있도록 typed `scenes[]` surface를 추가한다.
  - 최소 scene field
    - `sceneNumber`
    - `sceneType`
    - `sceneTypeLabel`
    - `startTimeSec`
    - `endTimeSec`
    - `durationSec`
    - `badgeLabel`
    - `visualGuide`
    - `subtitleScript`
    - `audioScript`

## 현재 구현 주의점

- generation direct edit API는 없고 revision + regenerate 경로가 표준이다.
- planning 응답은 새 문서 용어보다 현재 DTO 필드명을 유지하고 있다.
- frontend DTO alignment는 endpoint 교체가 아니라 response/request surface 보강으로 진행한다.
