# API Shapes

## 중요 response

- `ProjectDetailResponse`
  - 현재 단계, failure surface, 최신 기획안 / generation 상태를 담는다.
- `BenchmarkAnalysisResponse`
  - 훅, 스토리 구조, CTA, 자막 밀도, 컷 리듬, fallback 상태 같은 레퍼런스 분석 결과를 담는다.
- `IntakeResponse`
  - `normalizedFormPayload.fixed_inputs`
    - `face_exposure_plan`, `target_duration_sec`, `upload_platforms`, `shoot_environment`를 핵심으로 담는다.
    - `shoot_planned`는 legacy nullable field로 남을 수 있다.
  - `normalizedFormPayload.missing_fields`
    - planning에서 다시 확인해야 할 전략적 빈값을 담는다.
  - `normalizedFormPayload.input_quality`
    - 고정 입력 잠금 completeness와 follow-up slot을 담는다.
  - `oneLineIntro`
    - 초기 아이디어 / 만들고 싶은 이야기 seed로 해석한다.
- `PlanningResponse`
  - 현재 질문, 선택지, 기획 방향 제안, 기획안 요약, 남은 슬롯 상태를 담는다.
  - `canonicalSlotState`
    - 표준 5대 인터뷰 슬롯 상태를 담는다.
    - `required_slots`, `filled_slots`, `missing_slots`, `supporting_slots`, `slot_status`를 기준으로 읽는다.
    - revise 흐름에서는 `reopened_slots`, `priority_slots`, `revision_target_slots`, `requested_values`, `revision_summary`를 함께 읽는다.
- `BriefSummaryResponse`
- `BriefDetailResponse`
  - 승인 가능한 기획안 버전과 보정 메모를 담는다.
- `GenerationResponse`
  - Scene별 산출물, quality surface, artifact metadata를 담는다.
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
