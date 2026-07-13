# Benchmark edit_pace 길이 제한 장애 수정 계획

## 목표

AI가 반환한 50자 초과 `editPace` 설명문을 손실 없이 저장하고, `benchmark_analyses` 및 `benchmark_analysis_views` INSERT가 PostgreSQL `SQLState 22001`로 실패하지 않도록 한다.

## 확인된 근본 원인

- `BenchmarkAnalysis.editPace`와 `BenchmarkAnalysisView.editPace`가 모두 `varchar(50)`이다.
- `BenchmarkAnalysisCompleteRequest.editPace`에는 길이 제한이 없다.
- persistence mapper는 `trimToNull()`만 적용하며 길이를 줄이지 않는다.
- AI 계약은 `editPace`를 짧은 enum이 아니라 자연어 설명으로 반환할 수 있다.
- 실제 운영 실패는 `benchmark_analyses` INSERT의 `value too long for type character varying(50)`이다.
- Temporal payload 크기 경고와 SceneScriptResolution 보정은 이번 DB 실패의 직접 원인이 아니다.

## 설계 결정

- `editPace`는 의미를 보존해야 하는 자연어 분석 결과이므로 50자로 자르지 않는다.
- 두 테이블의 컬럼을 `TEXT`로 확장한다.
- Java 타입과 API 계약은 `String`으로 유지한다.
- 운영 DB 변경은 Hibernate `ddl-auto=update`에만 의존하지 않고 명시적 PostgreSQL DDL로 수행한다.
- DB 제약 오류의 Temporal 재시도 정책과 AI failure cause 노출 개선은 별도 후속 작업으로 분리한다.

## 변경 범위

### 엔티티

- `api-server/src/main/java/com/java/bukae/project/entity/BenchmarkAnalysis.java`
- `api-server/src/main/java/com/java/bukae/project/entity/BenchmarkAnalysisView.java`

두 `edit_pace` 매핑을 다음과 같이 변경한다.

```java
@Column(name = "edit_pace", columnDefinition = "TEXT")
private String editPace;
```

### 테스트

- `api-server/src/test/java/com/java/bukae/project/runtime/ProjectRuntimeInternalServiceTest.java`
- `api-server/src/test/java/com/java/bukae/project/persistence/PostgresPersistenceSmokeTest.java`

### 운영 DDL

현재 저장소에는 활성 Flyway/Liquibase 경로가 없으므로 `ops/database/2026-07-13-benchmark-edit-pace-text.sql`을 배포 DDL의 단일 기준으로 사용한다.

```sql
BEGIN;

SET LOCAL lock_timeout = '5s';

ALTER TABLE benchmark_analyses
    ALTER COLUMN edit_pace TYPE text;

ALTER TABLE benchmark_analysis_views
    ALTER COLUMN edit_pace TYPE text;

COMMIT;
```

## 구현 순서

### Slice 1. 실제 PostgreSQL 실패 재현 테스트 작성

1. 50자를 충분히 초과하는 한국어 `editPace` fixture를 만든다.
2. `PostgresPersistenceSmokeTest`의 기존 Testcontainers/PostgreSQL 스타일과 전제조건을 따른다.
3. 현재 `varchar(50)` 매핑에서 `BenchmarkAnalysis.saveAndFlush()`가 실패하는 red test로 운영 장애를 재현한다.
4. 같은 값이 `BenchmarkAnalysisView`까지 저장되어야 한다는 최종 기대값을 함께 고정한다.

**완료 조건**

- 변경 전에는 실제 PostgreSQL 길이 제약으로 실패하고, 변경 후에는 두 엔티티가 모두 저장되는 executable regression이 준비된다.

### Slice 2. 서비스 계약 보조 테스트 작성

1. `ProjectRuntimeInternalServiceTest`에서 benchmark completion 요청의 긴 값이 `BenchmarkAnalysis`에 잘리지 않고 전달되는지 검증한다.
2. `BenchmarkAnalysisView.update()`가 같은 긴 값을 그대로 보존하는지 검증한다.
3. 이 테스트는 변경 전에도 통과할 수 있는 서비스 계약 보조 테스트이며 DB 장애 재현 테스트가 아님을 명시한다.

**완료 조건**

- 서비스 계층이 긴 문자열을 자르거나 변형하지 않는 계약이 고정된다.

### Slice 3. 엔티티 매핑 및 운영 DDL 추가

1. 두 엔티티의 `edit_pace`를 `TEXT`로 변경한다.
2. 운영 DDL의 단일 기준 파일로 `ops/database/2026-07-13-benchmark-edit-pace-text.sql`을 추가한다.
3. `ops/database/README.md`에 실행·검증·중단 절차와 이 저장소의 수동 운영 DDL 규칙을 기록한다.
4. SQL은 반복 실행 가능 여부를 확인하거나, 일회성 실행 절차와 사전 확인 쿼리를 문서화한다.
5. DDL 실행 전 현재 타입을 확인한다.

```sql
SELECT table_name, column_name, data_type, character_maximum_length
FROM information_schema.columns
WHERE table_name IN ('benchmark_analyses', 'benchmark_analysis_views')
  AND column_name = 'edit_pace';
```

**완료 조건**

- Java mapping과 운영 PostgreSQL schema가 모두 `TEXT`로 일치한다.

### Slice 4. 통합 검증 및 배포 확인

1. Java 21을 활성화한다.
2. 관련 runtime unit test를 실행한다.
3. PostgreSQL smoke test 전제조건을 확인하고 실행한다.
4. 전체 backend test 또는 관련 모듈 test를 실행한다.
5. 운영 DDL을 저트래픽 시간에 먼저 적용한다.
6. backend 배포 후 50자 초과 fixture 또는 실패한 benchmark submission 재시도로 저장 성공을 확인한다.
7. 다음 항목을 확인한다.
   - `benchmark_analyses.edit_pace` 전체 문자열 보존
   - `benchmark_analysis_views.edit_pace` 전체 문자열 보존
   - `persistBenchmarkAnalysis` 성공
   - 동일 workflow에서 `recordProjectFailure`가 호출되지 않음

## 검증 명령 후보

로컬 Gradle task 이름을 확인한 뒤 저장소 관례에 맞는 명령을 확정한다.

```bash
java -version
cd api-server
./gradlew test --tests '*ProjectRuntimeInternalServiceTest'
./gradlew postgresTest --tests '*PostgresPersistenceSmokeTest'
./gradlew test
```

현재 backend 테스트는 Java 21이 필요하다. Java 21이 활성화되지 않은 환경에서는 테스트 성공을 주장하지 않는다.

## 배포 순서

1. 운영 DB backup/복구 지점을 확인한다.
2. 두 컬럼의 현재 타입과 장기 실행 transaction 여부를 확인한다.
3. 명시적 DDL을 실행한다.
4. 컬럼이 `text`인지 재조회한다.
5. backend 코드를 배포한다.
6. 실패했던 project/submission 또는 동일 조건의 fixture로 persistence를 검증한다.

## 롤백

- 애플리케이션 코드는 기존 `String` 타입과 호환되므로 코드만 이전 버전으로 되돌릴 수 있다.
- DB를 즉시 `varchar(50)`로 축소하지 않는다. 50자 초과 데이터가 생긴 뒤에는 축소가 실패하거나 데이터 손실이 발생한다.
- 꼭 축소해야 한다면 먼저 50자 초과 행을 조회하고 별도의 데이터 보존·정규화 결정을 거친다.

```sql
SELECT benchmark_analysis_id, length(edit_pace)
FROM benchmark_analyses
WHERE length(edit_pace) > 50;

SELECT project_id, length(edit_pace)
FROM benchmark_analysis_views
WHERE length(edit_pace) > 50;
```

## 위험 평가

- 데이터 손실 위험: 낮음. 제한을 넓히는 변경이다.
- 애플리케이션 호환성 위험: 낮음. Java/API 타입은 그대로 `String`이다.
- 운영 위험: 낮음~중간. `ALTER TABLE`이 짧은 `ACCESS EXCLUSIVE` lock을 잡을 수 있다.
- 롤백 위험: 중간. 긴 데이터가 저장된 뒤 DB 타입 축소는 비가역적일 수 있다.

## Git 선행조건

- 현재 저장소는 계획 파일을 제외하면 깨끗하지만 삭제된 upstream을 추적하는 `feat/history-credit-mvp`에 있다.
- 원격에 `develop`이 존재하지 않는다.
- 구현 전 최신 `origin/main`을 fetch하고 전용 `fix/benchmark-edit-pace-length` 브랜치를 생성한다.
- 기존 stale branch에서는 구현하지 않는다.

## 후속 과제

이번 장애 수정과 분리해 다음을 별도로 계획한다.

1. `DataIntegrityViolationException` 등 영구 오류를 Temporal non-retryable로 분류
2. AI workflow failure classifier가 Temporal의 중첩 `.cause`를 읽도록 개선
3. `scene_script_resolution_debug` 등 대용량 진단 데이터를 Temporal persistence payload 전에 분리·압축
