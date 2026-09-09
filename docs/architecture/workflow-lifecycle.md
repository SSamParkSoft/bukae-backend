# Workflow Lifecycle

## 폐기한 진입 경로와 유지 경계

- 프로젝트 benchmark 제출 서비스와 intake/planning/brief 공개 API 및 전용 응답 DTO는 제거됐다. 이들의 전용 outbox enqueue도 제거됐으며 신규 사용자 흐름으로 설명하지 않는다.
- Direct Reference guide의 service, recovery scheduler, workflow-start event listener/publisher, 전용 context assembler 및 생성 factory는 제거됐다.
- project 생성/취소, 일반 generation 요청/조회, reference template preparation, 공용 Temporal dispatch/activity 및 저장 결과 조회는 유지한다.
- 아래 planning/benchmark 상태·callback 규칙은 남은 내부 소비/저장 경계다. 폐기 API의 신규 요청을 허용한다는 뜻이 아니다.
- DB 테이블·컬럼·과거 행은 이 코드 정리에서 삭제하거나 변환하지 않는다.

## backend 책임

- 단계별 write model과 project status를 유지한다.
- workflow signal을 올바른 시점에 보낸다.
- workflow outbox dedupe는 사용자/API command identity와 runtime attempt identity를 분리한다.
- `attemptId`, `__retryAttemptId`, trace id, timestamp 같은 volatile field는 outbox dedupe hash에 직접 반영하지 않는다.
- 같은 semantic command가 중복 제출되면 기존 outbox row를 재사용하고, 명시적 retry command는 기존 실패 command와 분리한다.
- 결과와 failure를 projection/API로 노출한다.
- retryable AI failure는 frontend가 같은 단계에서 재시도할 수 있도록 projection failure와 retry action을 함께 제공한다.
- 저장된 planning 실패 surface는 `planning`으로 기록한다.
- generation retry는 실패한 request를 재사용하지 않고 새 generation request를 만든다.
- planning result/failure callback은 `attemptId`가 현재 active attempt와 일치할 때만 projection을 변경한다.
- generation result/failure callback은 `generationRequestId`가 현재 active generation view와 일치할 때만 projection을 변경한다.
- stale callback은 정상적인 비동기 지연으로 보고 project 상태를 변경하지 않는다.
- benchmark 분석 구조 검증 실패는 `recordProjectFailure` activity가 요청의 `benchmarkSubmissionId`에 정확히 연결된 project/submission/view를 `FAILED`로 투영한다. 중첩 Temporal payload와 offset timestamp는 activity 경계에서 정규화하고 machine field는 저장 길이에 맞춘다. lock 순서는 `project FOR UPDATE → submission FOR UPDATE`다.
- 동일 failure callback은 `project_failure:v2` runtime callback receipt를 기준으로 멱등 처리한다. 이미 receipt가 있으면 `NOOP_DUPLICATE` acknowledgement를 반환하고 failure event, telemetry, credit refund를 다시 만들지 않는다.
- benchmark ID가 없는 legacy callback은 `ANALYZING` submission 후보가 정확히 하나인 경우에만 호환 처리하고, 0개/복수면 fail-closed한다. acknowledgement의 `benchmarkSubmissionId`에는 generationRequestId를 넣지 않는다.
- benchmark reservation이 존재하지 않는 failure는 credit 상태 `ABSENT` no-op으로 처리하되 FAILED projection은 보존하고, 실제 ledger/DB 오류는 재시도 대상으로 남긴다.

## Common reference lifecycle

- Legacy Common admission/write execution is retired. Existing Common rows and history/detail reads remain unchanged for audit and display; no old row conversion is performed.
- The reusable Common workflow/dispatch names now form the reference-ideation execution boundary only. Legacy contract rows are rejected before DB status marking, lease recovery/claim, or AI invocation.
- Reference ideation runs on `reference-intelligence-lifecycle`, uses persistence activities on `reference-intelligence-persistence`, and reserves the configured `reference-ideation` credit cost in the same transaction as admission and dispatch creation. A completed result settles the reservation's recorded amount; failed, canceled, or expired terminal paths release it idempotently. Existing ideation rows without a reservation remain free and are never charged retroactively. Terminal callbacks are fenced by the locked ideation and dispatch rows before the credit ledger operation, so late success cannot complete a refunded result or charge twice.

## Renewal and Reference recovery fences

- Successful subscription renewal is finalized by one local transaction after provider I/O: account lifecycle lock → renewal attempt → source subscription → payment transaction. The replacement subscription and first-period credit grant use the immutable renewal snapshot; a late or contradictory provider callback remains `REVIEW_REQUIRED`.
- Renewal reconciliation is target-only, max-one, and query-only. It claims the exact reviewed attempt once, calls the provider outside the database transaction, never calls `chargeBilling`, and settles only a validated `DONE` response with matching order, amount, currency, and payment identity.
- Reference persistence has an exact recovery target fence. The target may return `RECOVERY_DEFERRED`/`PERSISTING` while its reservation remains `RESERVED`; verified history recovery must match reference, source, user, event, payload digest, and persistence acknowledgement before settling that reservation. Missing, malformed, or payment-conflicting evidence hard-stops as `P007`/`REVIEW_REQUIRED`.
