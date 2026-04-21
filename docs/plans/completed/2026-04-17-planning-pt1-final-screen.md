# AI 기획 pt.1 최종 화면 설계

Status: completed
Completed at: 2026-04-21

## 완료 요약

- `AI 기획 pt.1`은 질문 카드 기반 인터뷰 화면으로 구현됐다.
- 선택/직접 입력 답변은 `slot_answer` planning message로 저장되고, `workspace_entered` marker로 pt.2 워크스페이스 진입을 기록한다.
- pt.2 채팅 화면은 내부 control message를 숨기고 스크롤 가능한 workspace로 동작한다.

## 목적

`AI 기획 pt.1`은 더 이상 "추천 기획안을 먼저 고르는 브리지 화면"이 아니다.  
최종안에서는 `기획 프리세팅`과 `분석 결과`만으로 부족한 정보를 AI가 판단하고, 그 부족 슬롯을 질문 카드로 생성해 사용자가 빠르게 응답하는 인터뷰 시작 화면이 된다.

핵심 목표는 다음과 같다.

- 사용자가 직접 무엇을 더 입력해야 할지 고민하지 않게 한다.
- AI가 부족 슬롯을 판단해서 질문을 먼저 꺼낸다.
- 질문마다 선택지형 답변을 우선 제공해 빠르게 응답하게 한다.
- 충분한 답변이 쌓이면 그 다음 단계에서 기획 워크스페이스로 넘어간다.

## Figma 기준 화면 구조

참조 노드:

- `3763:5355` (`AI기획1`)

화면 특징:

- 좌우 2열 기준으로 질문 카드가 보인다.
- 기본은 4개를 먼저 노출하고, category상 필수 정보가 더 필요하면 최대 6개까지 확장할 수 있다.
- 각 카드에는 아래 요소가 있다.
- `Q1`부터 이어지는 질문 번호
  - 짧은 질문 제목
  - 분석/프리세팅 기반 질문 근거 텍스트
  - 2열 배치의 선택지 버튼 묶음
- 각 카드의 선택지는 최대 6개까지 보일 수 있다.
- 선택된 선택지는 `rgba(255,255,255,0.32)` 계열의 강조 상태를 가진다.
- 아직 선택되지 않은 선택지는 `rgba(255,255,255,0.08)` 계열의 비활성 상태를 가진다.
- 하단 우측 `다음 단계` 버튼은 답변이 충분할 때만 활성화돼야 한다.

이 화면은 "질문 프리뷰"가 아니라 실제 응답 화면이다.

## 사용자 플로우

1. 사용자가 `기획 프리세팅`을 완료한다.
2. backend/AI는 `benchmark + intake + existing fact sheet`를 읽고 현재 부족한 슬롯을 계산한다.
3. 부족 슬롯 중 우선순위가 높은 질문 카드를 만든다. 기본은 4개이며 필요하면 최대 6개까지 확장한다.
4. 사용자는 각 카드에서 제안형 선택지를 누른다.
5. 선택한 답변은 즉시 draft 상태에 쌓이거나, 최소한 `planning/messages` 전송 전에 구조화된 응답 후보로 저장된다.
   - 현재 하네스 구현은 선택/직접 입력 시 즉시 `messageType=slot_answer`와 `payload.answer_source=planning_pt1`로 서버에 저장한다.
6. 필수 슬롯 충족도가 기준선에 도달하면 `다음 단계`가 활성화된다.
7. `다음 단계`를 누르면 `AI 기획 pt.2` 워크스페이스로 이동한다.
   - 현재 하네스 구현은 `messageType=workspace_entered`와 `payload.transition_type=pt1_complete`로 진입 marker를 저장한다.

## 과거 구현과의 차이

과거 구현은 아래 흐름에 가까웠다.

- `candidateAngles`를 먼저 보여준다.
- 선택한 기획안을 기준으로 `planning-enter-workspace`를 누른다.
- 일부 `clarifyingQuestions`는 보조 질문처럼 노출된다.

최종안은 아래로 바뀌어야 한다.

- `candidateAngles`는 pt.1의 중심이 아니다.
- pt.1의 중심은 `clarifyingQuestions` 또는 typed slot questions다.
- 질문 수집이 먼저이고, 각도 선택이나 winning angle 확정은 pt.2 또는 내부 상태에서 처리한다.
- 사용자가 "무엇을 만들고 싶은지" 더 설명해야 할 때, AI가 그 부족 항목을 찾아 질문해야 한다.

## 질문 생성 규칙

### 질문 생성 입력

- `benchmark analysis`
- `normalized_analysis_tabs`
- `deep_dive_analysis`
- `intake fixed inputs`
  - `categoryPreset`
  - `faceExposurePlan`
  - `targetDurationSec`
  - `shootPlanned`
  - `shootEnvironment`
  - `coreMaterial`
- 기존 `fact_sheet`
- 기존 `canonicalSlotState`
- 이전 `planning messages`
- revise / refresh 흐름이면 `revision_focus`

### 질문 생성 목표

- 현재 비어 있거나 불충분한 슬롯을 식별한다.
- category별 우선순위에 따라 가장 중요한 슬롯부터 고른다.
- `idea_maturity`는 별도 질문 카드로 묻지 않고 `coreMaterial`과 초기 응답 구체성으로 내부 추론한다.
- 각 슬롯마다
  - 왜 이 질문을 묻는지
  - 레퍼런스에서 어떤 근거가 연결되는지
  - 어떤 선택지가 현실적인지
  를 같이 제공한다.

### 질문 카드 수

- 기본은 4장
- 최소 1장, 최대 6장
- 부족 슬롯이 4개보다 적으면 남는 카드는 렌더링하지 않는다.
- category상 필수 정보가 더 필요하면 5~6장까지 확장한다.
- 카드 수를 채우기 위해 의미 없는 fallback 질문을 넣지 않는다.

## 질문 DTO 목표

pt.1 화면용 질문은 기존 `clarifyingQuestions`를 확장하거나 정규화한 아래 구조를 만족해야 한다.

```json
{
  "questionId": "q_hook_point",
  "slotKey": "hook_point",
  "title": "Q1",
  "question": "이번 영상의 첫 인상은 어떤 방향으로 가져가고 싶나요?",
  "referenceInsight": "레퍼런스는 초반 3초 안에 문제 제기를 먼저 던져 시청 정지를 유도했습니다.",
  "reasonWhyAsked": "현재 훅 방향이 비어 있어 기획 톤이 분기되지 못하고 있습니다.",
  "options": [
    { "optionId": "a", "label": "문제 제기형", "value": "문제 제기형", "selected": false },
    { "optionId": "b", "label": "결과 선공개형", "value": "결과 선공개형", "selected": false }
  ],
  "allowCustom": true,
  "required": true
}
```

추가 원칙:

- `title`은 화면상 `Q1`, `Q2`처럼 보일 수 있지만, 실제 식별은 `questionId`와 `slotKey`가 담당한다.
- `referenceInsight`는 카드 상단의 긴 설명 블록에 대응한다.
- `reasonWhyAsked`는 backend/AI 내부 판단 근거로 보존하고, 필요 시 툴팁/숨김 패널로 쓸 수 있다.
- `options`는 최대 6개까지 허용한다.
- 선택지는 항상 제안형 우선이며, `직접 입력`은 별도 보조 수단으로 둔다.

## 슬롯 충족도와 다음 단계 조건

`다음 단계`는 단순히 카드를 한 번 클릭했다고 열리면 안 된다.

활성화 조건:

- 필수 슬롯 5개 중 category 기준으로 필요한 슬롯이 최소 기준 이상 채워짐
- `canonicalSlotState.missing_slots`가 허용 임계치 이하로 줄어듦
- supporting slot 중 planning 품질에 직접 영향을 주는 값이 확보됨
  - `target_duration_sec`
  - `face_plan`
  - `shoot_environment` 또는 촬영 불가 판단
  - `core_material`

초기 권장 기준:

- required slot 5개 중 최소 3개 이상 채워짐
- 최우선 priority slot 2개는 반드시 채워짐
- 질문 카드가 아직 0개이면 다음 단계는 비활성화
- frontend는 draft 답변을 보조로 보되, 최종 활성화 판단은 `canonicalSlotState`를 우선

## pt.1 / pt.2 역할 분리

### pt.1

- 부족 슬롯 탐지
- 질문 카드 렌더링
- 선택지 기반 응답 수집
- 다음 단계 진입 가능 여부 판정

### pt.2

- 선택된 방향을 더 길게 대화형으로 다듬기
- 열린 슬롯 재질문
- 브리프 미리보기 / 수정 / 승인
- revise 흐름 처리
- 채팅 thread는 화면 높이에 맞춰 스크롤
- assistant/user avatar는 assets 아이콘 사용
- 내부 control message는 transcript에서 숨김

즉 pt.1은 "인터뷰 시작 화면", pt.2는 "기획 워크스페이스"다.

## 하네스 영향

변경 대상:

- `docs/architecture/agent-test-runtime.md`
- `docs/product/planning-flow.md`
- `docs/product/slot-interview-spec.md`
- `docs/harness/runtime-contract.md`
- `docs/harness/frontend-dto-alignment.md`

구현 대상:

- `agent-test-modern-ui.js`
- `agent-test-runtime.js`
- planning projection normalization layer
- planning smoke tests

## 구현 우선순위

1. planning projection에 `questionId/slotKey/referenceInsight/options/allowCustom/required`를 보장
2. pt.1 화면을 질문 카드형 캔버스로 교체
3. 선택지 클릭 시 structured answer draft를 저장
   - 완료: `slot_answer` planning message로 저장한다.
4. `다음 단계` 활성화 규칙을 `canonicalSlotState` 기반으로 교체
   - 완료: required 3개 이상과 priority 2개 충족 기준을 사용한다.
5. pt.2는 현재 workspace를 유지하되 진입 조건만 조정
   - 완료: `workspace_entered` marker와 스크롤 가능한 채팅 workspace를 사용한다.
