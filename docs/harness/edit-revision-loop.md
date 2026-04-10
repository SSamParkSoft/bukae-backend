# Edit Revision Loop

## 문서 목적

- 유저가 결과를 고쳐달라고 요청했을 때 backend 하네스가 어떤 API 루프를 검증해야 하는지 정의한다.

## 현재 표준 루프

1. planning message 제출
2. brief revise 제출
3. brief approve
4. generation 재실행

## 중요한 해석

- 현재 backend는 산출물 direct edit API보다 revision + regenerate 루프를 제공한다.
- 따라서 하네스는 "수정 요청이 적절한 단계로 되돌아가는가"를 검증해야 한다.

## 검증 포인트

- planning 수정 요청이 `submitPlanningMessage`로 기록되는가
- brief 수정 요청이 `revision_note`로 남는가
- project status가 `PLANNING_IN_PROGRESS`로 복귀하는가
- 재승인 후 generation이 다시 시작되는가
