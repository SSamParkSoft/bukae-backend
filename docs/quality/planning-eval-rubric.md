# Planning Eval Rubric

## 확인 항목

- planning 응답이 현재 질문, 선택지, 남은 슬롯, 기획 방향 제안을 충분히 담는가
- pt.1 질문 surface가 target slot을 빠뜨리지 않는가
- AI가 정상 응답에서 일부 target slot을 누락했을 때 `source=fallback` 질문이 보강되고, frontend가 일반 질문처럼 렌더링할 수 있는가
- fallback 질문이 readiness/slot score를 규칙으로 올리는 신호로 오해되지 않는가
- `refresh-options`가 별도 signal이 아니라 planning message로 안정적으로 처리되는가
- pt.2 답변 payload가 `question_text`, `raw_answer`, `slot_key`, `question_id`를 포함하는가
- pt.2에서 score=2 usable 이상 답변 슬롯이 반복 질문되지 않는가
- 사용자에게 촬영 구도, 감정 표현, 카피 문장처럼 AI가 결정할 실행 디테일을 과도하게 요구하지 않는가
- 승인 가능한 기획안 상태가 명확한가
- planning failure가 올바른 화면으로 전달되는가
- 기획 방향 선택 후 채팅 작업실 전환이 안정적인가
