# AI Backend Contracts

## 역할 분리

- backend
  - 프로젝트 생성과 단계별 입력 API를 제공한다.
  - workflow start / signal을 보낸다.
  - `project-persistence` worker로 projection을 갱신한다.
  - DTO surface와 agent-test UX를 제공한다.
- ai
  - 레퍼런스 영상 분석, fast pt.1 질문 생성, pt.2 대화형 기획안 생성, 산출물 생성 activity를 실행한다.
  - fallback 분석과 failure 분류를 수행한다.
  - persistence payload를 조립한다.

## 공통 도메인 언어

- `reference analysis`
- `fixed inputs`
- `slot interview`
- `plan`
- `generation outputs`

## 운영 토폴로지

- AWS `api-server`가 Temporal client와 persistence worker를 함께 실행한다.
- GPU 서버의 `bukae-ai` worker가 `project-lifecycle` queue를 소비한다.
- 배포 환경에서는 `APP_TEMPORAL_ENABLED=true`가 전제이며, 꺼져 있으면 backend는 fail-fast로 거절한다.

## 현재 핵심 계약

- workflow name: `ProjectWorkflow`
- workflow id: `project-{project_id}`
- workflow queue: `project-lifecycle`
- persistence queue: `project-persistence`
- `POST /planning/refresh-options`는 별도 signal이 아니라 `refresh_request` 타입의 planning message로 변환된다.
- MVP에서 `submitIntake`는 heavy planning engine을 바로 실행하지 않는다.
  - `submitIntake` 이후 AI worker는 `PRODUCT_PROMOTION` fast pt.1 질문 생성만 수행한다.
  - `planning_workspace_entered` planning message는 pt.2 detail mode 진입 기록이다.
  - `slot_answer`는 pt.1 슬롯 저장 / 경량 병합 대상으로 보고, 답변마다 blueprint / critic / repair pipeline을 실행하지 않는다.
  - pt.2의 `free_text`, `revision_note`, `refresh_request`도 heavy planning을 즉시 실행하지 않는다.
  - heavy planning은 final generation 직전 1회만 실행한다.
- intake payload는 상품 정보 외에도 공통 고정 입력을 포함한다.
  - `faceExposurePlan: string`
    - canonical value: `face-cam | part-shot | voiceover | no-face`
  - `targetDurationSec: number`
    - UI는 bucket 선택형으로 받고 backend에는 대표 초 값으로 보낸다.
  - `shootPlanned: boolean | null`
    - UI 표시/입력창 토글용 legacy nullable field다.
    - backend normalized payload, AI fact sheet, planning/generation 품질 판단의 canonical field가 아니다.
  - `shootEnvironment: string`
    - 제작 환경 / 사용 가능 소스 조건을 담는 canonical 촬영 제약이다.
  - intake UI는 `analysis -> fixed input` handoff surface여야 하며, 분석 요약 재노출 후 선택형-first로 고정 입력을 잠근다.
  - planning bridge는 이 값을 `filled_slots`와 generation context로 전달한다.
- planning response는 `canonicalSlotState`를 함께 노출한다.
  - MVP 상품홍보 필수 슬롯: `core_subject`, `target_audience`, `viewer_problem`, `main_benefit`, `proof_source`, `cta_goal`, `benchmark_transfer_intent`, `production_constraints`
  - supporting slot: `target_duration_sec`, `face_plan`, `shoot_environment`, `core_material`
  - `readiness_level`: `BLOCKED | INSUFFICIENT | DRAFTABLE | ACTIONABLE | HIGH_CONFIDENCE`
  - pt.1 질문 카드 surface는 `clarifyingQuestions` 또는 동등한 typed question list로 제공하며, 필요한 필드 수만큼 모두 노출할 수 있어야 한다.
  - pt.1 질문 prompt는 전체 benchmark raw payload가 아니라 benchmark compact context만 사용한다.
  - pt.2 projection은 `detail_gap_state`, `next_question`, `ready_to_finalize` surface를 읽을 수 있어야 한다.
  - pt.2 질문 문장은 `clarifyingQuestions[0].question`과 `assistantMessage`에 같은 의미로 노출된다.
  - revise 흐름에서는 `reopened_slots`, `priority_slots`, `revision_target_slots`, `requested_values`가 포함되어 수정 요청으로 다시 열린 슬롯을 surface에서 바로 읽을 수 있다.
- generation execution context는 planning 단계의 `canonicalSlotState`를 포함할 수 있다.
- generation 결과 surface는 `revision_hints`를 함께 담아 scene/script 재작성 포커스를 추적할 수 있어야 한다.

## 수정 시 같이 볼 곳

- ai 저장소의 같은 이름 문서
- `docs/architecture/workflow-lifecycle.md`
- `docs/index.md`
- gateway 및 DTO 구현
