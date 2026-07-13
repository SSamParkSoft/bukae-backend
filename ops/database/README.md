# 수동 운영 DDL

이 디렉터리는 Flyway/Liquibase가 관리하지 않는 운영 PostgreSQL 스키마 변경의 단일 기준을 보관합니다. 파일명은 `YYYY-MM-DD-변경-설명.sql` 형식을 사용하며, 적용 여부와 적용 환경은 배포 기록에 별도로 남깁니다.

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
