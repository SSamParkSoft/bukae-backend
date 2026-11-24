# 수동 운영 DDL

이 디렉터리는 Flyway/Liquibase가 관리하지 않는 운영 PostgreSQL 스키마 변경의 단일 기준을 보관합니다. 파일명은 `YYYY-MM-DD-변경-설명.sql` 형식을 사용하며, 적용 여부와 적용 환경은 배포 기록에 별도로 남깁니다.

## 관리자 Pro 선물 (2026-11-24)

운영 DB에는 `2026-11-24-admin-pro-gifts.sql`을 먼저 적용한다. 기존 결제·영수증과 유료 기간을 유지하며, 선물 이력과 다음 청구 유예일을 추가한다. API와 갱신 워커 배포 및 상태 확인을 마친 뒤 첫 지급을 실행한다. 이미 지급한 이용권이 있으면 유예일을 읽는 버전으로만 롤백한다. 이전 워커는 원래 유료 종료일에 청구할 수 있다.

운영 Swagger는 `APP_ADMIN_SWAGGER_ENABLED=true` 설정을 사용한다. 관리자는 기존 `/admin/swagger`에 접속해 Authorize에 관리자 액세스 토큰을 입력한다. `POST /api/v1/admin/pro-gifts`에서 등록 이메일과 이번 지급용 UUID(`requestId`)를 전송한다. 응답의 대상과 시작·종료 시각으로 지급을 확인한다. 응답 유실이나 결제 처리 중 충돌로 재시도할 때는 같은 ID를 사용한다. 다른 ID는 한 달을 추가 지급한다.

## 무제한 요금제 전환 (2026-09-15)

현재 전환 기준은 `2026-09-15-unlimited-plan-reset.sql`이다. 아래 Credit Policy 문단들은 과거 마이그레이션 기록이며 전환 후 재적용하지 않는다.

이 전환은 승인된 테스트·팀원 결제 데이터를 초기화한다. 결제·구독·결제수단·크레딧을 비우고 기존 활성 계정에 새 Beta 분석 2회를 제공한다. 사용자 신원, 프로젝트 결과와 보관기간 설정·트리거는 유지한다. 과거 테스트 구독의 권한은 초기화하며, 만료 후 지속 권한은 전환 후 Pro 이용부터 기록한다. 새 요금제의 이용 기록이 존재할 수 있는 재실행은 테이블 존재 검사로 거부한다.

적용 순서:

1. 구버전 API와 worker의 신규 접수를 중지하고 기존 테스트 workflow를 완료하거나 취소한다. 실행 중인 구버전 작업은 새 이용 기록이 없으므로 전환 후 이어서 실행하지 않는다.
2. 대상 DB 스냅샷을 확보한 뒤 `psql --set ON_ERROR_STOP=1 --file ops/database/2026-09-15-unlimited-plan-reset.sql`을 대상 연결에서 수동 실행한다.
3. `2026-09-15-unlimited-plan-verification.sql`을 실행하고 새 앱을 Hibernate `validate`로 시작한다.
4. 같은 계약의 Frontend와 Backend를 연결한 후 접수를 재개한다. 공개 `/user/plan`, `/artifacts/use` 계약은 [요금제 API](../../docs/api/unlimited-plan.md)를 따른다.

SQL은 자동 배포에 연결하지 않는다. 이 파괴적 스키마 전환 후 구버전 앱만 되돌리면 동작하지 않는다. 되돌릴 때는 접수를 중지하고 전환 전 DB 스냅샷과 구버전 앱을 함께 복원한다. 새로운 사용 기록이 생긴 뒤의 복원은 해당 기록을 잃으므로 별도 복구 판단이 필요하다.

## `benchmark edit_pace` TEXT 전환

`2026-07-13-benchmark-edit-pace-text.sql`은 다음 두 컬럼을 `varchar(50)`에서 `text`로 확장합니다.

- `public.benchmark_analyses.edit_pace`
- `public.benchmark_analysis_views.edit_pace`

기존 값과 Java의 `String` 계약은 그대로 유지됩니다. 이 파일은 운영 DB에 자동 적용되지 않습니다.

### 실행 전 확인

1. 대상 DB와 `public` 스키마가 맞는지 확인합니다.
2. 아래 조회 결과가 정확히 두 행이며, 두 컬럼이 `character varying(50)` 또는 이미 `text`인지 확인합니다.

```sql
SELECT table_name, column_name, data_type, character_maximum_length
FROM information_schema.columns
WHERE table_schema = 'public'
  AND table_name IN ('benchmark_analyses', 'benchmark_analysis_views')
  AND column_name = 'edit_pace'
ORDER BY table_name;
```

3. 가능하면 트래픽이 적은 시간에 실행합니다. `ALTER TABLE`은 짧게 `ACCESS EXCLUSIVE` 잠금을 요청합니다.

### 실행

저장소 루트에서 대상 환경의 접속 문자열을 명시하고 실행합니다.

```bash
psql "$DATABASE_URL" \
  --set ON_ERROR_STOP=1 \
  --file ops/database/2026-07-13-benchmark-edit-pace-text.sql
```

스크립트는 하나의 트랜잭션에서 두 컬럼을 변경하며 `lock_timeout`을 5초로 제한합니다. 컬럼이 없거나 예상하지 않은 타입이면 사전 검증에서 중단됩니다. 이미 `text`인 환경에서도 재실행할 수 있지만 불필요한 잠금을 피하기 위해 적용 이력을 먼저 확인합니다.

### 성공 확인

스크립트의 마지막 조회와 실행 후 별도 조회에서 두 행 모두 다음과 같아야 합니다.

- `data_type = text`
- `character_maximum_length IS NULL`

그다음 50자를 초과하는 `editPace`를 포함한 benchmark 분석 저장 경로를 실행해 저장 성공 여부를 확인합니다.

### 중단 및 실패 처리

- 5초 안에 잠금을 얻지 못하면 DDL을 강행하지 않고 전체 트랜잭션이 실패합니다. 트래픽과 장기 트랜잭션을 확인한 뒤 다시 실행합니다.
- 첫 번째 또는 두 번째 `ALTER TABLE`이 실패하면 `ON_ERROR_STOP=1`과 트랜잭션에 의해 두 변경 모두 커밋되지 않습니다.
- 실행 중 임의로 중단했다면 세션 종료 후 위 사전 확인 쿼리로 실제 타입을 다시 확인합니다. 성공 여부를 추정하지 않습니다.
- 스키마나 타입이 예상과 다르다는 오류가 나면 SQL을 우회하지 말고 실제 운영 스키마를 먼저 확인합니다.

### 롤백 주의사항

애플리케이션 코드는 이전 버전도 PostgreSQL `text`를 Java `String`으로 읽을 수 있으므로, 장애 시 코드는 이전 버전으로 되돌릴 수 있습니다. DB 컬럼은 즉시 `varchar(50)`으로 축소하지 않습니다. 변경 후 50자를 초과하는 값이 저장되면 축소가 실패하거나 데이터 손실을 유발할 수 있습니다.

꼭 축소해야 한다면 먼저 영향을 확인하고 데이터 보존·정규화 방식을 별도로 결정합니다.

```sql
SELECT benchmark_analysis_id, length(edit_pace)
FROM public.benchmark_analyses
WHERE length(edit_pace) > 50;

SELECT project_id, length(edit_pace)
FROM public.benchmark_analysis_views
WHERE length(edit_pace) > 50;
```

## Credit Policy v1 스키마와 개발 데이터 초기화

관련 파일:

- `2026-07-13-credit-policy-v1-schema.sql`: 비파괴 수동 DDL
- `2026-07-13-credit-policy-v1-phase2b-upgrade.sql`: Phase 2A 원장을 예약 생명주기 스키마로 승격하는 보존형 ALTER DDL
- `2026-07-13-dev-test-credit-reset.sql`: 개발/테스트 전용 파괴적 초기화

Flyway/Liquibase는 도입하지 않습니다. 새 애플리케이션을 먼저 실행해 Hibernate `update`로 테이블을 만들지 않습니다. 반드시 DDL 선적용 후 애플리케이션을 `SPRING_JPA_HIBERNATE_DDL_AUTO=validate`로 시작합니다.

### 배포 차단 조건

다음 중 하나라도 충족하지 않으면 새 백엔드를 배포하지 않습니다.

1. 대상 DB가 `public.users(id uuid primary key)`, `public.user_credits`, `public.credit_history` 구조인지 확인하지 못함
2. 기존 `user_credits` 중 `users.id`가 없는 orphan 행이 존재함
3. 새 DDL 적용 기록과 사후 컬럼/제약 확인이 없음
4. 개발 크레딧을 폐기하기로 한 환경에서 사전 count와 백업을 완료하지 않음
5. 런타임 `SPRING_JPA_HIBERNATE_DDL_AUTO`가 `validate`가 아님

### 1. 사전 count와 orphan 확인

```sql
SELECT 'credit_history' AS table_name, count(*) FROM public.credit_history
UNION ALL
SELECT 'user_credits', count(*) FROM public.user_credits;

SELECT count(*) AS orphan_wallet_count
FROM public.user_credits wallet
LEFT JOIN public.users app_user ON app_user.id = wallet.user_id
WHERE app_user.id IS NULL;
```

### 2. 삭제 전 백업

초기화가 허용된 개발/테스트 환경도 백업 파일 생성과 보관 위치 확인을 먼저 수행합니다.

```bash
mkdir -p "backups"
pg_dump "$DATABASE_URL" \
  --data-only \
  --table=public.user_credits \
  --table=public.credit_history \
  --file="backups/credit-before-v1-$(date +%Y%m%d-%H%M%S).sql"
```

스키마 적용 후 새 테이블에 데이터가 존재하는 환경은 `credit_buckets`, `credit_events`, `credit_allocations`도 백업 대상에 추가합니다.

### 3. 스키마 DDL 선적용

아직 credit policy 테이블이 없는 DB에는 전체 schema 파일을 적용합니다.

```bash
psql "$DATABASE_URL" \
  --set ON_ERROR_STOP=1 \
  --file ops/database/2026-07-13-credit-policy-v1-schema.sql
```

DDL은 기존 크레딧 데이터를 자동으로 삭제하지 않습니다. 5초 안에 잠금을 얻지 못하거나 실제 users PK/기존 컬럼/orphan 상태가 예상과 다르면 전체 트랜잭션이 중단됩니다.

이미 Phase 2A의 `original_amount`, `remaining_amount`, event/allocation `amount` 컬럼이 존재하는 DB에는 전체 schema 파일 대신 upgrade 파일을 적용합니다. 기존 grant 원장은 `SETTLED` 상태와 committed 금액으로 보존됩니다.

```bash
psql "$DATABASE_URL" \
  --set ON_ERROR_STOP=1 \
  --file ops/database/2026-07-13-credit-policy-v1-phase2b-upgrade.sql
```

두 파일을 임의 순서로 혼용하지 말고 적용 전 `information_schema.columns`로 현재 단계가 신규/Phase 2A/Phase 2B 중 어디인지 확인합니다.

### 4. 개발/테스트 크레딧 초기화

운영에서는 실행하지 않습니다. 자동 배포/애플리케이션 시작 스크립트에도 연결하지 않습니다. DBA가 대상 DB 자체에 안전 marker를 먼저 설정해야 합니다. 운영 DB에는 marker를 설정하지 않거나 반드시 `production`으로 둡니다.

```sql
ALTER DATABASE your_development_database SET app.credit_reset_marker = 'development';
```

새 연결에서 marker가 확인된 뒤, 확인 문구와 실제 DB 이름을 함께 전달합니다.

```bash
psql "$DATABASE_URL" \
  --set ON_ERROR_STOP=1 \
  --set credit_reset_confirmation=RESET_DEV_TEST_CREDITS \
  --set expected_database=your_development_database \
  --file ops/database/2026-07-13-dev-test-credit-reset.sql
```

삭제 순서는 FK 역순인 `credit_allocations → credit_events → credit_buckets → credit_history → user_credits`입니다. `users` 및 프로젝트 데이터는 삭제하지 않습니다. 스크립트가 출력하는 실행 전후 count를 배포 기록에 보관합니다.

### 5. validate 기동과 사후 확인

```bash
export SPRING_JPA_HIBERNATE_DDL_AUTO=validate
cd api-server
./gradlew bootRun
```

첫 balance 조회 후 해당 사용자에 대해 아래 결과가 각각 한 행이고 잔액이 3,000이어야 합니다.

```sql
SELECT balance FROM public.user_credits WHERE user_id = '<user-uuid>';
SELECT * FROM public.credit_buckets WHERE user_id = '<user-uuid>';
SELECT * FROM public.credit_events WHERE user_id = '<user-uuid>';
SELECT * FROM public.credit_allocations WHERE user_id = '<user-uuid>';
SELECT * FROM public.credit_history WHERE user_id = '<user-uuid>';
```

장애 시 애플리케이션은 이전 버전으로 되돌릴 수 있습니다. 새 테이블은 즉시 제거하지 않으며, 초기화된 개발 크레딧 복원이 필요하면 검증한 `pg_dump` 백업을 별도 트랜잭션에서 복구합니다.

## Phase 3A Pro 구독 상태 스키마

`2026-07-14-credit-policy-v1-phase3a-subscriptions.sql`은 Phase 2B 원장 데이터에 손대지 않고 `subscriptions`, `subscription_periods`만 추가합니다. 사용자별 진행 중 구독(ACTIVE/CANCEL_SCHEDULED) partial unique와 구독별 period index unique를 DB에서 강제합니다.

```bash
psql "$DATABASE_URL" \
  --set ON_ERROR_STOP=1 \
  --file ops/database/2026-07-14-credit-policy-v1-phase3a-subscriptions.sql
```

이 단계는 PG 결제, 크레딧 지급, 만료 scheduler, 취소·환불 계산, top-up을 포함하지 않습니다. 생성되는 월별 기간 상태의 초기값은 `SCHEDULED`이며 Phase 3B 지급 로직 전에는 변경하지 않습니다. DDL 적용 후 애플리케이션은 계속 `SPRING_JPA_HIBERNATE_DDL_AUTO=validate`로 시작합니다.

### Phase 3B 런타임 주의사항

Phase 3B는 새 컬럼 없이 기존 Phase 2B/3A 인덱스와 unique key를 사용합니다. 별도 DDL은 없습니다. 런타임 scheduler는 due `SCHEDULED` candidate를 찾고 각 period를 독립 `REQUIRES_NEW` 트랜잭션의 `FOR UPDATE SKIP LOCKED`로 claim합니다. `period_start_at < service_end_at`으로 이미 획득한 회차는 구독이 정상 종료된 뒤에도 backfill하지만, REFUNDED subscription/period는 지급하지 않습니다. 지급은 period별 PLAN 7,000이며 실제 지급 시각부터 3개월 뒤에 bucket을 만료합니다. 만료는 available 금액만 차감하고 reserved는 유지합니다. 만료 뒤 system release로 돌아온 reserved 금액은 24시간 grace가 적용된 새 expiry cycle에서 다시 만료됩니다. 지급·만료 한 건이 실패해도 dispatcher가 다음 candidate를 계속 처리합니다.

구독 terminal/refund 전이와 지급의 고정 잠금 순서는 `subscriptions → subscription_periods`이며, 향후 환불 구현도 이 순서를 따라야 합니다. 크레딧 만료는 advisory claim 뒤 `user_credits → credit_buckets` 순서를 유지합니다.

### Phase 3D 구독 사용·해지·환불·Account

Phase 3C 뒤 `2026-07-14-credit-policy-v1-phase3d-subscription-lifecycle.sql`을 적용합니다. 이 additive DDL은 예약 발생 시각 기준 period 사용 감사 컬럼, 해지 종료 keyset, 구독 환불 prepare/review 상태와 reconciliation index를 추가하고 기존 데이터를 보존합니다. 런타임 락 순서는 `project → work item → subscriptions → subscription_periods → user_credits/credit ledger`이며 현금 환불 port 호출은 DB 트랜잭션 밖에서만 수행합니다. 운영 adapter는 fail-closed이고 local/test manual adapter만 활성화됩니다. public 현금 환불 endpoint는 없습니다.

이 런타임에도 PG 결제, purchase endpoint, top-up, 취소·환불 금액 계산, period `USED` 판정, account API는 포함하지 않습니다.

### Phase 3C 충전 런타임 주의사항

Phase 3A 뒤 `2026-07-14-credit-policy-v1-phase3c-top-up.sql`, 이어서 `2026-07-14-credit-policy-v1-phase3c-refund-saga-fix.sql`을 적용합니다. 구매 명령은 `BILLING_PURCHASE_ENABLED=false`이면 입력·자격·결제 adapter보다 먼저 차단되며 public controller나 외부 PG 승인/취소 호출은 없습니다. 운영 profile은 disabled adapter만 사용하고 local/test profile만 manual 상태 adapter를 사용합니다. 결제 완료 지급은 `subscriptions → top_up_purchases → user_credits` 순서로 잠그고 entitlement를 다시 확인합니다. 환불 prepare/finalize/compensate 트랜잭션은 `top_up_purchases → user_credits → credit_buckets → credit_events/credit_allocations` 순서를 유지하며 provider 호출은 트랜잭션 밖에서 수행합니다. `REFUND_PENDING`은 크레딧 hold 상태이고, provider 결과가 불명확하거나 DB 후속 처리가 실패하면 hold를 유지한 `REVIEW_REQUIRED`로 남깁니다. 정상 환불 command는 provider 호출 전에 committed 사용과 outstanding reservation이 모두 없는지 검증하며 system failure full release 뒤에는 다시 허용됩니다.
### PG 연동 전 수동 결제 기록

`2026-07-15-billing-payment-transactions.sql`은 `/pricing`에서 결제 완료를 재현할 때와 실제 PG 어댑터로 교체한 뒤에 공통으로 사용하는 `payment_transactions` 테이블을 추가합니다. 이 파일은 Pro 구매의 멱등키, 결제 상태, 구독 연결을 저장하지만 실제 PG 승인이나 환불을 수행하지 않습니다.

운영 DB에는 실제 결제 플래그를 끈 상태에서 적용하고, 적용 뒤 `SPRING_JPA_HIBERNATE_DDL_AUTO=validate`로 기동합니다. 수동 결제 어댑터는 `local`/`test` 프로필에서만 빈으로 등록됩니다.

### Account withdrawal lifecycle (Task 2, default-off)

`2026-07-16-account-withdrawal-lifecycle.sql`은 users lifecycle timestamp, same-identity
tombstone, withdrawal cleanup lease, and the additive credit-event type constraint을 추가합니다.
이 파일은 Supabase/운영 DB에 자동 적용하지 않으며, 적용 전 Task 1의 read-only
`2026-07-17-account-withdrawal-schema-verification.sql` 결과를 보관해야 합니다.

격리된 PostgreSQL/Testcontainers 또는 승인된 비운영 DB에서만 다음 순서를 검증합니다.

```bash
psql "$DATABASE_URL" --set ON_ERROR_STOP=1 \
  --file ops/database/2026-07-16-account-withdrawal-lifecycle.sql
SPRING_JPA_HIBERNATE_DDL_AUTO=validate ./gradlew -p api-server test
```

기존 행의 ID·금액·행 수를 먼저 기록하고 DDL을 두 번 적용해도 보존되는지 확인합니다.
운영 배포 전에는 `APP_ACCOUNT_WITHDRAWAL_ENABLED=false`와 빈 canary allowlist를 유지하고,
`APP_ACCOUNT_IDENTITY_PEPPER`를 JWT/refresh/cookie secret과 다른 32바이트 이상 값으로
설정합니다. 회원탈퇴 기능의 실제 활성화와 destructive cleanup은 후속 Task의 canary gate에서
별도로 승인합니다.

### Account identity pepper 운영 계약

`APP_ACCOUNT_IDENTITY_PEPPER`는 단일 production HMAC 키이며 평상시 rotation하지 않습니다.
원본은 승인된 secret-manager escrow에 복구 가능하게 보관하고 배포 전 복구 점검을 완료합니다.
배포 주입 위치는 GitHub Actions Secret `APP_ACCOUNT_IDENTITY_PEPPER`
(`.github/workflows/deploy-api.yml`의 SSM env 생성 단계)입니다.

키 변경은 일반 secret 교체가 아닙니다. current+legacy dual-read, 이전 digest 검증·migration,
`account_identity_tombstones` 충돌 및 재가입 검증을 포함한 별도 승인 없이는 금지합니다.

old key 폐기 전 tombstone/backfill 검증을 완료하고, 이 계약을 만족하지 못하면 배포를 중단합니다.
key-version 컬럼이나 별도 key-version schema는 추가하지 않습니다.

### Project retention v3 backfill (Query Editor canonical)

`2026-07-26-project-retention-v2-backfill.sql`은 Query Editor의 statement/transaction 경계에서
`ON COMMIT DROP` 임시 테이블이 사라지는 문제가 확인되어 superseded 되었습니다. 이 파일은 다시
실행하지 않습니다. 기존 v2 파일은 이력 보존용으로 남아 있습니다.

운영 canonical 순서는 다음과 같습니다.

1. `2026-07-26-project-retention-v2.sql`을 먼저 적용합니다.
2. 적용 성공을 확인한 뒤 `2026-07-26-project-retention-v3-backfill.sql`을 실행합니다.

v3 backfill은 candidate 생성·fail-closed 검증·update·최종 검증을 하나의 `DO` statement로
원자적으로 실행하며, 성공 시 명시적으로 임시 테이블을 제거합니다. 운영 실행 전에는 별도
승인과 read-only candidate 진단을 완료하고, strict/enforcement/purge flag는 별도 승인 전까지
false로 유지합니다.

### Project retention v4 display snapshot (approval required)

`2026-07-26-project-retention-v4-display.sql`은 기존 v2/v3를 수정하지 않는 additive migration입니다.
`retention_display_main_text`와 `retention_display_thumbnail_storage_key`를 nullable로 추가하고,
thumbnail key의 project scope 및 `LEGACY_EXEMPT`/`PURGED` tombstone null residue를 DB에서 검증합니다.

적용 순서는 v2 schema → v3 backfill 완료 확인 → v4 display schema → compatibility writer 배포 →
read-only aggregate gate → v4 display backfill입니다. `2026-07-26-project-retention-v4-display-backfill.sql`은
시작 시 ACTIVE이면서 display가 비어 있는 project 집합을 row lock으로 캡처하고, exact retention
generation request와 연결된 benchmark analysis만 사용합니다. 전체 행 수를 고정하지 않으며, 새 completion은
writer가 처리합니다. 후보 부재·invalid·ambiguous·storage object missing은 해당 field를 NULL로 남깁니다.

v4 DDL/backfill은 운영 승인 전 실행하지 않습니다. strict platform, enforcement, purge flag는 계속 false로
유지하며, purge 성공 tombstone은 두 display field를 NULL로 scrub해야 합니다.
