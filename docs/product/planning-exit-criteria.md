# Planning Exit Criteria

## 목적

질문 종료는 턴 수가 아니라 `필드 존재 + 디테일 충분성`으로 판단한다. backend는 이 상태를 projection과 response DTO에 반영해야 한다.

## pt.1 종료 조건

- 카테고리별 canonical 필수 슬롯이 모두 채워졌다.
- pt.1 질문 카드가 모두 답변되었다.
- `planningArtifacts.pt1_question_context.ready_to_finalize=true`이고 `clarifyingQuestions`가 비어 있으면 pt.2를 스킵하고 `finalize_planning`을 보낸다.

## pt.2 종료 조건

- canonical 필드는 모두 존재한다.
- detail gap evaluator 기준으로 blocking gap이 없다.
- `planningArtifacts.ready_to_finalize=true` 또는 `planningSurface.ready_to_finalize=true`이고 `clarifyingQuestions`가 비어 있으면 `finalize_planning`을 보낸다.
- 구버전 payload는 `detail_gap_state.is_sufficient=true`를 fallback으로 볼 수 있다.
- 같은 field에 대한 추가 질문 2회 이후에도 개선이 없으면 현재 정보로 종료한다.

## 최종 생성 조건

- `messageType=finalize_planning`만 heavy planning pipeline을 실행한다.
- finalize 완료 후에만 `planning.readyForApproval=true`를 브리프 승인 준비 신호로 사용한다.

## 권장 상한

- pt.1: 필요한 필드 수만큼 모두 질문
- pt.2: 최대 5턴 이내
