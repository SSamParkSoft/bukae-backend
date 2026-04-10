# Agent Test Runtime

`agent-test`는 project 흐름을 사람이 직접 점검하는 QA 콘솔이자, 앞으로 에이전트가 검증 시나리오를 실행할 표준 surface다.

## 문서 목적

- 하네스가 `agent-test` 화면에서 어떤 API / projection / failure contract를 검증해야 하는지 정리한다.

## 검증 대상

- 페이지 전환 contract
- API sequence contract
- projection observable contract
- retry / failure contract

## 주요 페이지

- `agent-test.html`
- `agent-test-url.html`
- `agent-test-analysis.html`
- `agent-test-intake.html`
- `agent-test-chat.html`
- `agent-test-guide.html`

## 기대 역할

- URL 입력 -> 분석 -> 고정 입력 -> 슬롯 인터뷰 -> 기획안 승인 -> 산출물 생성 흐름을 실제 API로 재현
- loading / failure / retry 상태를 시각적으로 드러냄
- workflow 결과를 projection/API 기준으로 검증

## UI 레이어 contract

- `agent-test-runtime.js`는 상태 저장, polling, API 액션, draft 조립을 담당한다.
- `agent-test-modern-ui.js`는 최종 페이지 렌더링을 담당한다.
- 두 스크립트가 함께 로드되는 페이지에서는 runtime이 modern-ui 렌더러가 있으면 그쪽으로 위임한다.
- fatal error / missing project 같은 공통 fallback surface도 가능하면 modern-ui 렌더러를 먼저 사용한다.
- hub/url/analysis/chat/guide 같은 페이지별 렌더도 동일한 방식으로 modern-ui를 우선 사용하고, runtime 본문은 fallback renderer로만 남긴다.
- runtime fallback renderer는 상태 확인용 진단 패널 수준만 유지하고, 실제 작업 UI는 modern-ui에서만 확장한다.
- 새 UI 변경은 가능하면 modern-ui에 먼저 반영하고, runtime에는 상태/action helper만 유지한다.

## 분석 후 고정 입력 원칙

- `agent-test-analysis`는 benchmark 결과를 먼저 보여주고, 사용자는 그 결과를 읽은 뒤 category를 확정한다.
- `agent-test-intake`는 빈 intake 폼이 아니라 `analysis -> fixed input` handoff surface다.
- intake 상단에는 아래 분석 요약이 다시 보여야 한다.
  - `hookSummary`
  - `persuasionStructureSummary`
  - `editPace`
  - `subtitleStyleSummary`
  - `narrationStyleSummary`
  - `adaptableElements`
- 그 아래에서 planning 전에 잠글 고정 입력을 선택형으로 받는다.
  - category
  - face exposure mode
  - target duration bucket
  - upload platforms
  - shoot planned
  - shoot environment

## planning 질문 contract

- `agent-test-chat`은 자유대화 UI가 아니라 슬롯 인터뷰 workspace여야 한다.
- 기본 질문 순서는 아래 필수 슬롯을 따른다.
  1. `hook_point`
  2. `story_direction`
  3. `core_message`
  4. `target_reaction`
  5. `cta_goal`
- 각 질문은 가능하면 분석 근거를 먼저 보여주고, 선택지형 응답을 우선 제시해야 한다.
- 카테고리에 따라 첫 질문 슬롯은 달라질 수 있다.
  - 자기서사형 / 브이로그형: `hook_point`, `story_direction`, `achievement_point`, `target_reaction`
  - 상품 홍보형 / 리뷰형: `product_proof`, `core_message`, `target_reaction`, `cta_goal`
- 사용자의 답변이 부족하면 같은 슬롯에 대해 최대 2회까지 보완 질문을 허용한다.
- 필수 슬롯이 채워지면 planning은 `READY_FOR_APPROVAL`로 이동할 수 있어야 한다.

## 현재 intake surface 메모

- `agent-test-intake`는 모든 backend category enum을 선택 가능하게 유지한다.
- intake 제출 시 아래 고정 입력을 함께 보낸다.
  - `faceExposurePlan`
  - `narrationStyle`
  - `targetDurationSec`
  - `uploadPlatforms`
  - `shootPlanned`
  - `shootEnvironment`
- `shootPlanned=true`인데 `shootEnvironment`가 비어 있으면 planning에서 조건부 보완 질문이 다시 열릴 수 있다.
- `agent-test-chat`은 `canonicalSlotState`를 그대로 보여주며, revise 요청이 들어오면 `reopened_slots`와 `requested_values`를 함께 표시해야 한다.
- `agent-test-guide`는 `productionSurface.revision_focus`를 읽어 다시 열린 슬롯, scene/script 재작성 포인트, 권장 요청값을 보여줘야 한다.
- guide 화면에서 사용자가 수정 포인트 버튼을 누르면 `briefRevisionNote`가 자동으로 채워지고, 같은 화면에서 바로 `brief-revise`를 보낸 뒤 chat 화면으로 돌아가 planning 후속 질문을 이어갈 수 있어야 한다.
