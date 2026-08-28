# AGENTS

이 파일은 `bukae-backend`에서 에이전트가 작업을 시작할 때 읽는 짧은 맵이다.

## 저장소 역할

- `api-server`: Spring API, Temporal gateway, persistence activity worker, projection
- `worker`: 별도 worker 스크립트와 지원 도구

## project 경계에서 먼저 볼 파일

- `ARCHITECTURE.md`
- `docs/index.md`
- `docs/references/harness-engineering.md`
- `api-server/src/main/java/com/java/bukae/project/workflow/TemporalWorkflowGatewayImpl.java`
- `api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`

## 작업 기본 규칙

- project 단계 전이 의미가 바뀌면 `docs/architecture/workflow-lifecycle.md`를 함께 갱신한다.
- AI contract가 바뀌면 `docs/architecture/ai-backend-contracts.md`와 `docs/generated/workflow-signals.md`를 함께 갱신한다.
- Common reference의 내부 AI bundle과 public response bundle은 분리한다. `reference-analysis-common-insights-v3`는 sender/receiver canonical gate로, `reference-common-public-v3`는 create/history producer·consumer gate로 검증하며, tar를 외부에 전달할 때는 Backend cache에서 SHA-256과 `BUNDLE_DIGEST`를 다시 검증한 단일 archive만 publish한다.
- AI가 생성하는 자연어 설명 필드는 임의의 짧은 `varchar`로 저장하지 않는다. API 검증 계약과 DB 길이 제약을 일치시키고, 길이 회귀는 실제 PostgreSQL persistence 테스트로 보호한다.
- `../bukae_client` 프론트 코드는 담당자 승인 없이는 수정하지 않는다. Spring/API 수정 중 프론트 반영이 필요하면 필요한 응답 필드, mapper 변경점, 호환성 주의사항을 문서나 보고서로 넘기고 실제 코드는 수정하지 않는다.
- 크레딧이 걸린 비동기 terminal callback은 `project → work item → credit` 순서로 잠그고, 실패·취소 뒤 늦은 성공 callback이 결과를 무료로 확정하지 못하도록 상태와 정산을 함께 fencing한다.
- 수동 크레딧 DDL을 변경할 때는 이전 버전 실데이터 fixture에 upgrade SQL을 적용한 뒤 `ddl-auto=validate` 부팅과 CRUD, ID·행 수·금액 보존을 PostgreSQL에서 검증한다.
- PostgreSQL partial unique index는 Hibernate `ddl-auto=validate`만으로 검증되지 않으므로 실제 중복 insert 실패를 Testcontainers 테스트로 보호한다.
- 결제 provider의 늦거나 모순된 terminal callback을 조용히 무시하지 않는다. 크레딧을 안전하게 정산할 수 없으면 중복 발급 없이 `REVIEW_REQUIRED`와 감사 사유를 영속화한다.
- 환불 saga는 provider 결과를 DB terminal 처리보다 먼저 별도 트랜잭션에 영속한다. `SUCCEEDED` 이후 재조정은 DB 완료만 재시도하고 provider 환불을 다시 호출하거나 크레딧 hold를 보상하지 않으며, `UNKNOWN`은 권위 있는 상태 조회 전까지 `REVIEW_REQUIRED`로 유지한다.

## 최소 검증

- `python3 scripts/check_agent_docs.py`
- `cd api-server && ./gradlew test`
