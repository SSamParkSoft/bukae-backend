# API Shapes

## 중요 response

- `ProjectDetailResponse`
  - 현재 단계, failure surface, 최신 기획안 / generation 상태를 담는다.
- `BenchmarkAnalysisResponse`
  - 훅, 스토리 구조, CTA, 자막 밀도, 컷 리듬, fallback 상태 같은 레퍼런스 분석 결과를 담는다.
  - `normalized_analysis_tabs`를 public 분석 화면의 primary surface로 제공한다.
  - target normalized sections
    - `source`
    - `thumbnail`
    - `hook`
    - `structure`
  - 위 section은 frontend card rendering을 위한 안정 surface이며, `analysisRawPayload` path 추측을 대체한다.
  - backend는 조회 시 project prefix가 검증된 storage key만 사용해 `normalized_analysis_tabs.source.video.public_url`과 thumbnail signed URL을 매번 새로 채운다.
  - public `analysisRawPayload`는 소스/플랫폼/페이싱 같은 최소 호환 필드만 담고, source video fallback용 `source_asset.status/public_url`만 추가로 노출한다.
  - DB 저장본과 AI execution context의 raw payload는 planning/generation 내부 근거를 위해 별도로 유지한다.
- `BenchmarkSceneTranscriptsResponse`
  - `GET /api/v1/projects/{projectId}/benchmark-analysis/scene-transcripts` 응답이다.
  - 최신 완료 benchmark analysis의 `normalized_analysis_tabs.structure.scenes[].scene_transcript`를 typed camelCase DTO로 노출한다.
  - `available=false`이면 `unavailableReason`으로 `BENCHMARK_ANALYSIS_NOT_COMPLETED` 또는 `SCENE_TRANSCRIPTS_NOT_COLLECTED_FOR_ANALYSIS_VERSION`을 반환한다.
  - top-level `transcriptMode`는 `subtitle_dominant` 또는 `mixed_narration_subtitle`이며, 프론트 Step2의 스크립트 활용 옵션 제어에 사용한다.
  - 각 scene은 `spokenTranscript`, `onScreenText`, `overlayText`, `displayScript`, `transcriptAvailability`, `confidence`를 포함한다.
  - `overlayText`는 scene 동안 고정/반복 노출된 제목, 브랜드명, 계정명 같은 고정자막이며 `onScreenText` 본문 자막과 분리한다.
  - 기존 `BenchmarkAnalysisResponse.analysisRawPayload`에는 transcript 전체를 싣지 않는다.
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
  - `PlanningResponse`
  - 현재 질문, pt.1 질문 카드, 선택지, 기획 방향 제안, 기획안 요약, 남은 슬롯 상태를 담는다.
  - `clarifyingQuestions`
    - target typed question field
      - `questionId`
      - `slotKey`
      - `title`
      - `referenceInsight`
      - `question`
      - `options`
      - `allowCustom`
      - `required`
      - `reasonWhyAsked`
    - PT1/PT2 외부 API 응답 surface는 camelCase 필드를 우선 사용한다.
    - pt.1 화면에서는 우선순위가 높은 질문 카드를 필요한 필드 수만큼 surface 할 수 있다.
  - `canonicalSlotState`
    - 상품홍보 MVP 기준 canonical 8개 슬롯 상태를 담는다.
    - `required_slots`, `filled_slots`, `missing_slots`, `supporting_slots`, `slot_status`를 기준으로 읽는다.
    - 핵심 슬롯은 `core_subject`, `target_audience`, `hook_point`, `story_direction`, `core_message`, `target_reaction`, `proof_source`, `cta_goal`, `production_constraints`다.
    - revise 흐름에서는 `reopened_slots`, `priority_slots`, `revision_target_slots`, `requested_values`, `revision_summary`를 함께 읽는다.
  - `planningSurface`
    - PT2에서는 `detail_gap_state`, `ready_to_finalize`를 노출한다.
  - `assistantMessage`
    - PT2 질문이 있으면 `clarifyingQuestions[0].question`과 같은 의미의 질문 문장을 담는다.
    - PT2가 충분하면 최종 기획안 생성을 시작할 수 있다는 안내 문장을 담는다.
- `BriefSummaryResponse`
- `BriefDetailResponse`
  - 승인 가능한 기획안 버전과 보정 메모를 담는다.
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
