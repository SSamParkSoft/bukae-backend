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

## business exception alert observability

- Controller 레벨 `BusinessException`은 frontend가 받은 `ErrorResponse.traceId`로 추적한다.
- 기본값에서는 4xx `BusinessException`을 Slack으로 보내지 않는다. `app.alert.business-4xx.enabled=true`가 켜진 임시 진단 구간에만 warning alert를 보낸다.
- 5xx 성격의 `BusinessException`은 critical alert를 보낸다.
- Slack alert context 필수 항목
  - `TraceId`
  - `User`
  - `API`
  - `Status`
  - `Error Code`
  - `Client IP`
  - `Why`
  - `Request Payload`
- `Request Payload`는 `ContentCachingRequestWrapper`로 body가 캐싱된 경우에만 포함되며, 민감 필드 마스킹과 길이 제한을 적용한다.
- Discord alert는 아직 도입하지 않는다. 도입 시 Discord embed 제한(`field.value` 1024자, 전체 embed 6000자)을 기준으로 별도 formatter를 둔다.

## tracing 규칙

- 동일 시나리오에서 `projectId`는 전 단계에서 유지돼야 한다.
- revision branch는 `planningSessionId`와 `briefVersionId` 변화를 같이 기록해야 한다.
