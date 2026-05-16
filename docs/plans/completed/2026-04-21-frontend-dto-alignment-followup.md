# Frontend DTO Alignment Follow-up

Status: completed
Started at: 2026-04-21
Completed at: 2026-05-14

## 목적

Figma 기반 하네스 UI가 거의 최신화된 상태에서, 남은 DTO / normalized surface / Swagger / 테스트 gap을 후속 작업으로 관리한다.

## 기준 문서

- `docs/harness/frontend-dto-alignment.md`
- `docs/harness/runtime-contract.md`
- `docs/generated/api-shapes.md`
- `docs/product/planning-flow.md`

## 남은 작업 묶음

### 1. Category / intake surface

- [x] category alias 입력과 canonical 출력 정책을 public API 응답까지 점검한다.
- [x] `SubmitIntakeRequest`와 normalized payload에서 `shootEnvironment`, `coreMaterial`, custom field 정책을 확인한다.
- [x] `shootPlanned`는 backend 저장 필드로 유지하되, planning / generation 제약의 주된 서술값은 `shootEnvironment`를 중심으로 둔다.

### 2. Benchmark / planning normalized surface

- [x] `BenchmarkAnalysisResponse`의 normalized section 사용 범위를 Swagger/API docs에 반영한다.
- [x] PT1 `clarifyingQuestions` typed field를 docs와 smoke fixture 기준으로 고정한다.
- [x] `referenceInsight`, form question, field defaults가 frontend에서 path 추측 없이 렌더링되는지 확인한다.

### 3. Generation scene DTO

- [x] `GenerationResponse`에는 top-level typed `scenes[]`를 추가하지 않고, 현재 public preview surface를 `guidePreview.scenes[]`로 고정한다.
- [x] 기존 guide/script artifact fallback과 scene rendering 우선순위를 문서화한다.

결정:

- 완료 화면의 primary scene preview는 `GenerationResponse.guidePreview.scenes[]`다.
- scene card는 현재 AI guide payload의 raw snake_case key를 그대로 읽는다.
  - `scene_no`
  - `title`
  - `visual`
  - `shot_type`
  - `duration_sec`
  - `narration`
  - `caption`
  - `props`
  - `checklist`
- `GenerationResponse.scenes[]` 같은 top-level typed scene DTO는 이번 follow-up 범위에서 도입하지 않는다.
- top-level typed scene DTO가 필요해지면 frontend mapper, Swagger schema, compatibility window를 함께 잡는 별도 API contract migration으로 진행한다.

렌더링 / fallback 우선순위:

1. `guidePreview.scenes[]`
2. `guidePreview.script_payload` 또는 `scriptPreview`
3. `generationQualityReview`, `variantBundle`, `qaSurface`
4. `artifacts[]` metadata
5. 원문 상세 보기: `GET /generations/{generationRequestId}/artifacts/GUIDE_JSON`, `SCRIPT_MD`

## 완료 기준

- `docs/harness/frontend-dto-alignment.md`의 미완료 체크리스트가 active plan 또는 completed 항목으로 분류됐다.
- Swagger/API docs가 category alias, PT1 question shape, generation scene DTO 정책을 설명한다.
- `python3 scripts/check_project_contracts.py`가 통과한다.
