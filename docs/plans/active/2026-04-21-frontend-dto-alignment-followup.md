# Frontend DTO Alignment Follow-up

Status: active
Started at: 2026-04-21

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

- [ ] `GenerationResponse` 또는 `guidePreview`의 typed `scenes[]` 도입 여부를 결정한다.
- [ ] 기존 guide/script artifact fallback과 typed scene rendering 우선순위를 문서화한다.

## 완료 기준

- `docs/harness/frontend-dto-alignment.md`의 미완료 체크리스트가 active plan 또는 completed 항목으로 분류된다.
- Swagger/API docs가 category alias, PT1 question shape, generation scene DTO 정책을 설명한다.
- `python3 scripts/check_project_contracts.py`와 `npm run ui:smoke`가 통과한다.
