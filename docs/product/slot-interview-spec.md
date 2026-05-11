# Slot Interview Spec

## 목적

planning 화면은 자유채팅이 아니라 필수 기획 슬롯을 채우는 인터뷰 화면이다. backend는 질문, 선택지, 남은 슬롯 상태를 안정적으로 projection으로 노출해야 한다.

## 필수 슬롯

- `hook_point`
- `story_direction`
- `core_message`
- `target_reaction`
- `cta_goal`

## API 의미

- `GET /planning`
  - 현재 질문, 선택지, 기획 방향 제안, 남은 슬롯 상태를 읽는다.
- `POST /planning/messages`
  - 사용자의 인터뷰 응답을 보낸다.
- `POST /planning/refresh-options`
  - 새로운 기획 방향 제안을 요청한다.

## projection 기대값

- 현재 질문이 무엇인지 명확해야 한다.
- pt.1 화면은 현재 부족 슬롯/필드에 해당하는 질문 카드를 필요한 수만큼 렌더링할 수 있어야 한다.
- 이미 채워진 슬롯과 부족한 슬롯이 드러나야 한다.
- 수정 요청이 들어오면 다시 열린 슬롯과 우선순위 슬롯이 드러나야 한다.
- 자유입력과 제안형 선택지가 함께 설명 가능해야 한다.
- generation 이후에도 `productionSurface.revision_focus`와 연결돼, guide 화면에서 같은 슬롯을 브리프 수정 메모로 다시 투입할 수 있어야 한다.

## 현재 response contract

- `PlanningResponse.canonicalSlotState`
  - PT1 canonical 8개 슬롯 상태를 담는다.
  - `required_slots`, `filled_slots`, `missing_slots`, `supporting_slots`, `slot_status`를 포함한다.
  - revise 흐름에서는 `reopened_slots`, `priority_slots`, `revision_target_slots`, `requested_values`, `revision_summary`를 포함한다.
- `decisionCards`와 `clarifyingQuestions`는 사용자 상호작용 surface이고, 하네스는 슬롯 상태 판정 시 `canonicalSlotState`를 우선 본다.
- pt.1 카드 렌더링용 질문은 아래 typed contract를 지향한다.
  - `questionId`
  - `slotKey`
  - `title`
  - `referenceInsight`
  - `question`
  - `options`
  - `allowCustom`
  - `required`
  - `reasonWhyAsked`
- `clarifyingQuestions`는 현재 부족 슬롯/필드 수만큼 내려오는 PT1 질문 배치로 읽는다.
- frontend 완료 판정은 고정 질문 수 cap이 아니라 현재 내려온 질문 전체 답변 기준으로 본다.
- 각 질문 카드는 "이 질문을 왜 묻는지"와 "레퍼런스/분석에서 연결되는 근거"를 함께 보여줘야 한다.
- `GenerationResponse.productionSurface.revision_focus`
  - `reopened_slots`, `scene_rewrite_targets`, `script_rewrite_targets`, `requested_values`를 통해 generation에서 다시 열어야 할 인터뷰 슬롯을 추적한다.
  - `agent-test-guide`는 이 값을 바탕으로 `briefRevisionNote`를 빠르게 구성할 수 있어야 한다.
