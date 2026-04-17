# Observability Spec

## 문서 목적

- 하네스가 어떤 response field와 id를 추적해야 안정적으로 회귀를 잡을 수 있는지 정의한다.

## 필수 correlation key

- `projectId`
- `benchmarkSubmissionId`
- `planningSessionId`
- `briefVersionId`
- `generationRequestId`

## 주요 observable field

- project detail
  - `projectStatus`
  - `currentStep`
  - `failure`
- planning
  - `planningStatus`
  - `candidateAngles`
  - `decisionCards`
  - `clarifyingQuestions`
  - `canonicalSlotState`
  - `readyForApproval`
- brief
  - `briefStatus`
  - `briefSummary`
- generation
  - `generationStatus`
  - `guidePreview`
  - `scriptPreview`
  - `generationQualityReview`
  - `variantBundle`

## failure observability

- `failure.source`
- `failure.category`
- `failure.retryable`
- `failure.suggestedAction`
- `lastErrorCode`
- `lastErrorMessage`

## tracing 규칙

- 동일 시나리오에서 `projectId`는 전 단계에서 유지돼야 한다.
- revision branch는 `planningSessionId`와 `briefVersionId` 변화를 같이 기록해야 한다.
