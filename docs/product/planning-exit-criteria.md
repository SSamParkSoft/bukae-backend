# Planning Exit Criteria

## 목적

질문 종료는 턴 수가 아니라 `필드 존재 + 디테일 충분성`으로 판단한다. backend는 이 상태를 projection과 response DTO에 반영해야 한다.

## pt.1 종료 조건

- 카테고리별 canonical 필수 슬롯이 모두 채워졌다.
- pt.1 질문 카드가 모두 답변되었다.
- `planningArtifacts.pt1_question_context.ready_to_finalize=true`이고 `clarifyingQuestions`가 비어 있으면 pt.2를 스킵하고 `finalize_planning`을 보낸다.

## pt.2 종료 조건

정책 문장:

> PT2의 목표는 완성된 전략 문서를 사용자에게서 받아내는 것이 아니라, AI가 최종 기획안과 촬영가이드를 생성할 수 있는 최소 충분 단서를 확보하는 것이다. 사용자가 촬영 가능한 장면, 강조할 혜택, 타겟, CTA 중 핵심 정보를 제공했다면 구도, 연출, 감정 표현, 장면 순서는 AI가 추론한다. LLM evaluator는 점수와 blocking 여부를 판단하되, selector는 usable 이상의 슬롯을 반복 질문하지 않는다.

- canonical 필드는 모두 존재한다.
- detail gap evaluator 기준으로 blocking gap이 없다.
- `planningArtifacts.ready_to_finalize=true` 또는 `planningSurface.ready_to_finalize=true`이고 `clarifyingQuestions`가 비어 있으면 `finalize_planning`을 보낸다.
- 구버전 payload는 `detail_gap_state.is_sufficient=true`를 fallback으로 볼 수 있다.
- 같은 field에 대한 추가 질문 2회 이후에도 개선이 없으면 현재 정보로 종료한다.
- score=2 usable 이상인 슬롯은 MVP 기준으로 원칙적으로 재질문하지 않는다. 단, LLM evaluator가 해당 슬롯을 blocking gap으로 명시한 경우는 예외다.
- `viewer_problem`, `production_constraints`, `benchmark_transfer_intent`는 다른 핵심 슬롯에서 충분히 추론 가능하면 직접 답변이 없어도 종료 후보로 볼 수 있다.
- 촬영 구도, 컷 구성, 감정 표현, 장면 순서처럼 기획자가 결정할 수 있는 실행 디테일은 PT2 추가 질문 사유가 아니다.

## 최종 생성 조건

- `messageType=finalize_planning`만 heavy planning pipeline을 실행한다.
- finalize 완료 후에만 `planning.readyForApproval=true`를 브리프 승인 준비 신호로 사용한다.

## 권장 상한

- pt.1: 필요한 필드 수만큼 모두 질문
- pt.2: 최대 5턴 이내. MVP 기본 목표는 3-4턴 이내다.
