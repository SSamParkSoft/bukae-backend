# Workflow Lifecycle

## 사용자 경험 단계

1. URL 입력 및 멀티모달 분석
2. 고정 입력 수집
3. 대화형 기획 보조
4. 조건부 꼬리질문
5. 기획안 생성
6. 산출물 생성 및 검수

## backend 내부 해석

1. project 생성
  - 초기 엔티티와 projection을 만든다.
2. benchmark 제출 / 분석 조회
  - 레퍼런스 영상 분석 상태를 노출한다.
  - 동일 `normalizedSourceUrl`, 현재 `analysisVersion`, 7일 TTL 조건을 모두 만족하는 완료 benchmark 분석이 있으면 새 AI 분석 signal을 보내지 않고 기존 분석 payload를 project별 새 analysis row로 복제한다.
  - cache hit 시 project는 `BENCHMARK_ANALYZING`을 거치지 않고 `INTAKE_READY` / `INTAKE_FORM`으로 전이된다.
3. reference / category / intake 제출
  - 고정 입력과 라우팅 키를 저장한다.
  - `selectedCreationMode=reference_template` 선택은 generation 시작이 아니라 intake 제출 메타데이터로 저장하고, project를 `PLANNING_READY` / `PLANNING`으로 전이한다.
4. pt.1 fast 질문 생성
  - intake 제출 후 heavy planning이 아니라 `PRODUCT_PROMOTION` fast 질문 surface를 먼저 노출한다.
5. planning 메시지 주고받기
  - `slot_answer`는 pt.1 답변 저장 / 경량 병합으로 처리한다.
  - reference template 슬롯 값은 planning message payload로 접수한다. 슬롯 입력만으로 generation 요청을 만들지 않는다.
  - `planning_workspace_entered`는 pt.2 화면 진입 기록으로 저장하고, 기존 pt.1 질문 surface를 비운 뒤 finalize-ready projection으로 정리한다.
  - `free_text`, `revision_note`, `refresh_request`는 pt.2 디테일 보강 요청으로 전달한다.
6. brief 승인 또는 revision
  - 충분한 정보가 모이면 heavy planning 1회 실행 후 승인 가능한 기획안 버전을 읽기 모델로 노출한다.
7. generation 요청 / 조회
  - 산출물 생성 시작과 결과 조회를 담당한다.
8. generation feedback 기반 재기획
  - 산출물 피드백이 다시 planning revision으로 돌아가도록 연결한다.

## Direct Reference guide generation lifecycle

- 완료된 `REFERENCE_V1` 분석에서만 owner-scoped guide generation을 admission한다.
- 숨김 Project/승인 BriefVersion/`START_PROJECT` outbox를 먼저 commit하고, durable workflow start 이후 generation request와 기존 credit fence를 한 transaction으로 연결한다.
- 공개 Generation 상태는 기존 `QUEUED | PREPARING | GENERATING_GUIDE | GENERATING_SCRIPT | REVIEWING | COMPLETED | FAILED | CANCELLED`를 그대로 사용한다.
- START_PROJECT와 REQUEST_GENERATION 사이 crash window는 `workflow_started_at ASC, operation_id ASC` bounded scan으로 복구한다. `START_RECOVERY_REQUIRED`는 workflow run/time이 존재하고 generation request, credit event, request outbox가 모두 없는 상태만 허용한다.
- Reference direct branch는 기존 `ProjectWorkflow`와 AI renderer를 재사용하며, standard/benchmark project flow의 lifecycle 의미를 바꾸지 않는다.

## backend 책임

- 단계별 write model과 project status를 유지한다.
- workflow signal을 올바른 시점에 보낸다.
- workflow outbox dedupe는 사용자/API command identity와 runtime attempt identity를 분리한다.
- `attemptId`, `__retryAttemptId`, trace id, timestamp 같은 volatile field는 outbox dedupe hash에 직접 반영하지 않는다.
- 같은 semantic command가 중복 제출되면 기존 outbox row를 재사용하고, 명시적 retry command는 기존 실패 command와 분리한다.
- 결과와 failure를 projection/API로 노출한다.
- retryable AI failure는 frontend가 같은 단계에서 재시도할 수 있도록 projection failure와 retry action을 함께 제공한다.
- PT1은 intake 제출로 시작되지만 실패 surface는 `planning`으로 기록한다.
- generation retry는 실패한 request를 재사용하지 않고 새 generation request를 만든다.
- planning retry는 기존 planning session을 유지하되 `activeAttemptId`를 새로 발급한다.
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
- Reference ideation runs on `reference-intelligence-lifecycle`, uses persistence activities on `reference-intelligence-persistence`, and has no credit reservation/settlement/refund.

## Renewal and Reference recovery fences

- Successful subscription renewal is finalized by one local transaction after provider I/O: account lifecycle lock → renewal attempt → source subscription → payment transaction. The replacement subscription and first-period credit grant use the immutable renewal snapshot; a late or contradictory provider callback remains `REVIEW_REQUIRED`.
- Renewal reconciliation is target-only, max-one, and query-only. It claims the exact reviewed attempt once, calls the provider outside the database transaction, never calls `chargeBilling`, and settles only a validated `DONE` response with matching order, amount, currency, and payment identity.
- Reference persistence has an exact recovery target fence. The target may return `RECOVERY_DEFERRED`/`PERSISTING` while its reservation remains `RESERVED`; verified history recovery must match reference, source, user, event, payload digest, and persistence acknowledgement before settling that reservation. Missing, malformed, or payment-conflicting evidence hard-stops as `P007`/`REVIEW_REQUIRED`.
