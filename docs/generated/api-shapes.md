# API Shapes

## 중요 response

- `ProjectDetailResponse`
  - 현재 단계, failure surface, 최신 기획안 / generation 상태를 담는다.
- `IntakeResponse`
  - `category`
    - 프론트 8개 카테고리를 Spring category로 각각 보존한다.
    - 예: `information`은 `INFORMATION`, `tutorial`은 `TUTORIAL`로 분리한다.
  - `normalizedFormPayload`
    - `frontendCategoryKey`: 프론트 선택값 기반 key. 예: `self-narrative`
    - `categoryVariant`: AI prompt bundle 선택 key. 예: `self_narrative`
  - `normalizedFormPayload.fixed_inputs`
    - 카테고리별로 필드를 늘리지 않고 공통 fixed input을 유지한다.
    - `frontendCategoryKey`, `categoryVariant`, `category_custom`, `face_exposure_plan`, `face_exposure_custom`, `target_duration_sec`, `shoot_environment`, `core_material`를 핵심으로 담는다.
  - `normalizedFormPayload.missing_fields`
    - planning 전에 다시 확인해야 할 프리세팅 빈값을 담는다.
  - `normalizedFormPayload.input_quality`
    - 프리세팅 completeness와 follow-up slot을 담는다.
  - target request fields
    - `categoryCustom`
    - `faceExposureCustom`
    - `shootEnvironment`
    - `coreMaterial`
- `BriefSummaryResponse`
- `GenerationResponse`
  - Scene별 산출물, quality surface, artifact metadata를 담는다.
  - 현재 scene preview는 top-level typed `scenes[]`가 아니라 `guidePreview.scenes` raw surface에 들어 있다.
  - `guidePreview.scenes[]`
    - `scene_no`
    - `title`
    - `visual`
    - `shot_type`
    - `duration_sec`
    - `narration`
    - `caption`
    - `props`
    - `checklist`
  - `generationQualityReview`
    - generation 품질 평가 surface를 담는다.
  - `variantBundle`
    - 생성 variant 묶음과 선택 근거를 담는다.
  - `productionSurface.revision_focus`
    - 다시 열린 슬롯과 scene/script rewrite target을 담는다.
  - `guidePreview.generation_strategy_context.revision_hints`
    - generation이 어떤 수정 포커스를 적용했는지 추적하는 내부 surface다.
- `FailureSurfaceResponse`

자세한 필드는 실제 DTO 클래스를 기준으로 본다.

## CombinedHistoryPageResponse

`GET /api/v1/history`의 인증된 사용자 전역 history 응답이다.

```json
{
  "items": [
    {
      "itemType": "PROJECT|REFERENCE",
      "itemId": "uuid",
      "status": "COMPLETED|QUEUED|METADATA_PENDING|ANALYZING|PERSISTING|FAILED|EXPIRED",
      "occurredAt": "2026-08-01T12:00:00",
      "project": {
        "projectId": "uuid",
        "title": "string|null",
        "benchmarkUrl": "string|null",
        "thumbnailUrl": "string|null",
        "mainText": "string|null",
        "durationSeconds": 12.5,
        "generationRequestId": "uuid",
        "generationStatus": "COMPLETED",
        "createdAt": "2026-08-01T12:00:00",
        "updatedAt": "2026-08-01T12:00:00",
        "platformType": "YOUTUBE|null",
        "generationCompletedAt": "2026-08-01T12:00:00|null",
        "retentionPlan": "BETA|null",
        "expiresAt": "2026-08-31T12:00:00|null",
        "remainingDays": 30,
        "retentionStatus": "ACTIVE|null"
      },
      "reference": null
    },
    {
      "itemType": "REFERENCE",
      "itemId": "uuid",
      "status": "QUEUED",
      "occurredAt": "2026-08-01T12:00:00",
      "project": null,
      "reference": {
        "referenceAnalysisId": "uuid",
        "sourceId": "uuid",
        "title": "string|null",
        "platform": "YOUTUBE",
        "platformVideoId": "string",
        "status": "QUEUED",
        "failure": null,
        "createdAt": "2026-08-01T12:00:00",
        "updatedAt": "2026-08-01T12:00:00",
        "categoryIds": ["uuid"]
      }
    }
  ],
  "page": 0,
  "size": 5,
  "totalElements": 2,
  "totalPages": 1,
  "hasPrevious": false,
  "hasNext": false
}
```

`href`는 transport field가 아니다. Frontend navigation은 Project의 필수
`generationRequestId`로 `/shooting-guide?projectId={projectId}&generationRequestId={generationRequestId}&mode=history`,
Reference의 `referenceAnalysisId`로 `/reference?referenceAnalysisId={referenceAnalysisId}`를 구성한다.
