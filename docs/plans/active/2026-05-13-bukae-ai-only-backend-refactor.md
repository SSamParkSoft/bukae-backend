# Bukae AI Only Backend Refactor

Status: implemented locally; pending deployment/smoke confirmation
Started at: 2026-05-13

## 목표

`bukae-backend`를 `bukae-ai`와 연결된 `project` Temporal 제어 평면만 남기는 저장소로 보수적으로 축소한다. 최종 상태에서는 project benchmark/planning/brief/generation API, Temporal gateway, persistence worker, projection만 유지하고, legacy `studio` / `video` / `product` / `affiliate` / RabbitMQ / Celery worker 경로는 제거한다.

## 이번 계획의 원칙

- 다른 사람이 작업 중일 수 있으므로 관련 없는 변경은 되돌리지 않는다.
- 삭제는 `project` 경로 무영향 확인 -> legacy code 제거 -> 배포 설정 정리 -> DB cleanup migration -> 검증 순서로 진행한다.
- 현재 DB는 운영 전 단계이며 초기화 가능하다는 전제에 따라 legacy table drop migration을 같은 change set에 포함한다.
- frontend 코드는 수정하지 않고, retired endpoint 목록을 문서와 최종 보고에 명시한다.

## 적용 결과 요약

- `studio`, `video`, `product`, `affiliate`, `external/aliexpress`, `external/coupang`, `external/gemini`, mall config, RabbitMQ outbox source/test package를 제거했다.
- `worker/**`와 `.github/workflows/deploy-worker.yml`을 제거했다.
- `spring-boot-starter-amqp`, RabbitMQ 설정, commerce/Gemini Spring env, deploy-time RabbitMQ/commerce secrets injection을 제거했다.
- `docker-compose.yml`을 API 서버 단독 project-only stack으로 재구성했다.
- `UserController`는 `/api/v1/users/me`만 유지하고 `/api/v1/users/me/mall-configs`를 제거했다.
- `ProjectStorageAssetService`는 named legacy `apiRestTemplate` 대신 기본 `RestTemplate`을 사용한다.
- `V14__drop_legacy_worker_studio_commerce_tables.sql`을 추가해 legacy table을 정리한다.
- `README.md`와 `docs/harness/runtime-contract.md`를 project-only / `bukae-ai` Temporal runtime 기준으로 갱신했다.

## 검증 결과

- `python3 scripts/check_agent_docs.py`: PASS
- `python3 scripts/check_project_contracts.py`: PASS
- `cd api-server && ./gradlew compileJava compileTestJava`: PASS
- `cd api-server && ./gradlew test`: PASS
- `git diff --check`: PASS
- Ruby YAML parse for `.github/workflows/deploy-api.yml`, `docker-compose.yml`: PASS
- `docker compose config --quiet`: PASS

## 기준 문서와 현재 관찰 상태

- canonical architecture: `ARCHITECTURE.md`, `docs/index.md`
- project runtime 기준: `docs/architecture/system-overview.md`, `docs/architecture/ai-backend-contracts.md`, `docs/architecture/workflow-lifecycle.md`
- 현재 keep 대상 핵심 구현:
  - `api-server/src/main/java/com/java/bukae/project/**`
  - `api-server/src/main/java/com/java/bukae/project/workflow/TemporalWorkflowConfig.java`
  - `api-server/src/main/java/com/java/bukae/project/workflow/TemporalWorkerStartup.java`
  - `api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`
- 제거 전 legacy footprint snapshot:
  - `studio` main 59 files / test 6 files
  - `video` main 13 files / test 2 files
  - `product` main 26 files / test 7 files
  - `affiliate` main 5 files / test 1 file
  - `worker/src` 61 files / `worker/tests` 19 files / `worker/scripts` 7 files
- 제거 후 runtime split:
  - `api-server/src/main/resources/application.properties`는 `app.temporal.*`, auth/oauth/storage/env만 유지한다.
  - `docker-compose.yml`은 `api-server` 단일 service만 띄운다.
  - `worker/**`와 RabbitMQ/Celery deploy workflow는 제거됐다.

## 목표 상태

- backend는 `project` API + Temporal gateway + persistence worker + projection 저장소 역할만 유지한다.
- AI 실행은 `bukae-ai`가 `project-lifecycle` queue를 소비하는 단일 경로로 수렴한다.
- RabbitMQ exchange/queue, Celery worker, studio job outbox/listener, video rendering worker는 backend 저장소에서 제거한다.
- frontend가 계속 사용하는 project contract는 유지한다.
- project 경로와 무관한 legacy commerce/studio endpoint는 명시적으로 retire한다.

## Keep / Remove / Adapt Inventory

### Keep

- `api-server/src/main/java/com/java/bukae/project/**`
- `api-server/src/main/java/com/java/bukae/security/**`
- `api-server/src/main/java/com/java/bukae/user/**` 중 account/auth/credit 본체
- `api-server/src/main/java/com/java/bukae/common/**` 중 project runtime과 직접 관련된 공통 infra
- `api-server/src/main/resources/db/migration/V4__create_project_core_tables.sql`
- `api-server/src/main/resources/db/migration/V5__create_project_projection_tables.sql`
- `api-server/src/main/resources/db/migration/V6__create_project_audit_tables.sql`
- `api-server/src/main/resources/db/migration/V8__add_planning_artifacts_to_planning_views.sql`
- `api-server/src/main/resources/db/migration/V9__drop_requested_reference_points_from_benchmark_submissions.sql`
- `api-server/src/main/resources/db/migration/V10__remove_reference_selection_legacy_flow.sql`
- `api-server/src/main/resources/db/migration/V11__add_benchmark_submission_progress.sql`
- `api-server/src/main/resources/db/migration/V12__align_project_category_constraints.sql`
- `api-server/src/main/resources/db/migration/V13__recreate_refresh_tokens_for_hashed_sessions.sql`
- `scripts/check_agent_docs.py`
- `scripts/check_project_contracts.py`

### Remove

- Java legacy domains
  - `api-server/src/main/java/com/java/bukae/studio/**`
  - `api-server/src/main/java/com/java/bukae/video/**`
  - `api-server/src/main/java/com/java/bukae/product/**`
  - `api-server/src/main/java/com/java/bukae/affiliate/**`
- RabbitMQ / Celery bridge
  - `api-server/src/main/java/com/java/bukae/config/RabbitMQConfig.java`
  - `api-server/src/main/java/com/java/bukae/common/outbox/**` 중 Rabbit publisher와 studio outbox를 위해서만 존재하는 부분
  - `api-server/src/main/java/com/java/bukae/studio/event/StudioJobRabbitListener.java`
  - `api-server/src/main/java/com/java/bukae/studio/event/StudioDlqListener.java`
  - `api-server/src/main/java/com/java/bukae/studio/outbox/**`
- Python worker subtree
  - `worker/src/**`
  - `worker/tests/**`
  - `worker/scripts/**`
  - `worker/Dockerfile`
  - `worker/.env.example`
  - `worker/start.sh`
- legacy tests
  - `api-server/src/test/java/com/java/bukae/studio/**`
  - `api-server/src/test/java/com/java/bukae/video/**`
  - `api-server/src/test/java/com/java/bukae/product/**`
  - `api-server/src/test/java/com/java/bukae/affiliate/**`

### Adapt

- repo docs
  - `README.md`
  - `ARCHITECTURE.md`
  - `docs/index.md`
  - project 관련 architecture/product docs에서 studio/video/legacy worker 표현 제거
- local/dev runtime
  - `docker-compose.yml`을 project + Temporal 기준으로 다시 정의하거나, backend 단독 실행과 외부 Temporal/`bukae-ai` 의존을 명시하는 방향으로 단순화
- application/runtime env docs
  - RabbitMQ/Celery 변수 삭제 후 `APP_TEMPORAL_*` 중심으로 재정리
  - project 경로가 실제로 쓰는 storage/auth/oauth/env만 남기기
- shared user surface
  - `api-server/src/main/java/com/java/bukae/user/controller/UserController.java`의 `/api/v1/users/me/mall-configs` 경로는 commerce retire 범위로 분리 또는 삭제
  - 이 endpoint와 연결된 mall DTO/service/repository가 실제 어디에 존재하는지 먼저 다시 확인

### Confirm Before Delete

- `api-server/src/main/java/com/java/bukae/external/aliexpress/**`
- `api-server/src/main/java/com/java/bukae/external/coupang/**`
- `api-server/src/main/java/com/java/bukae/external/gemini/**`
- `api-server/src/main/java/com/java/bukae/config/GeminiConfig.java`
- `api-server/src/main/java/com/java/bukae/config/AppConfig.java`의 Gemini/외부 API client bean

이 영역은 naming상 commerce legacy에 가깝지만, 실제 참조를 다시 확인한 뒤 `product`/`affiliate` 삭제와 함께 제거할지 결정한다. 현재 quick scan 기준으로 `project/**`가 직접 의존하는 흔적은 보이지 않았다.

## Legacy HTTP Surface Inventory

다음 endpoint 묶음은 project workflow keep 범위 밖이므로 소비자 확인 후 retire 대상으로 본다.

- studio
  - `POST /api/v1/studio/jobs`
  - `GET /api/v1/studio/jobs/{jobId}`
  - `POST /api/v1/studio/jobs/{jobId}/cancel`
  - `POST /api/v1/studio/scripts/auto-create`
  - `POST /api/v1/studio/scripts/user-edit/script`
  - `POST /api/v1/studio/scripts/user-edit/guide`
  - `POST /api/v1/studio/meta/titles`
  - `POST /api/v1/studio/meta/descriptions`
  - `POST /api/v1/studio/meta/hashtags`
- video
  - `GET /api/v1/videos/{videoId}`
  - `GET /api/v1/videos`
  - `DELETE /api/v1/videos/{videoId}`
  - `POST /api/v1/videos/sequence`
- commerce
  - `POST /api/v1/products/search`
  - `POST /api/v1/product/deeplink`
  - `GET /api/v1/affiliate/coupang/reports/*`
  - `GET|POST /api/v1/users/me/mall-configs`

## 구현 Phases

### Phase 0. Baseline freeze

- `project` keep surface를 먼저 고정한다.
  - `docs/architecture/ai-backend-contracts.md`
  - `docs/product/frontend-api-contract.md`
  - Swagger `Project - Planning`, `Project - Brief`, `Project - Generation`
- 삭제 대상 endpoint, package, test, migration 후보를 체크리스트로 확정한다.
- 현재 배포/runtime에서 legacy endpoint 사용 여부를 access log나 frontend route inventory로 확인한다.

완료 기준:

- keep/remove/adapt 목록에 owner와 실제 소비자가 붙는다.
- project workflow smoke 기준이 문서로 고정된다.

### Phase 1. Java legacy domain 제거

- `studio`, `video`, `product`, `affiliate` controller/service/entity/repository/test를 제거한다.
- `UserController`의 mall-config endpoint를 별도 story로 떼거나 함께 제거한다.
- shared package에 남은 legacy enum/DTO import를 정리한다.
- `project/**`에서 legacy package import가 0인지 확인한다.

완료 기준:

- main/test source tree에서 legacy domain package가 사라진다.
- project package, auth/security/user core package만 남아도 compile graph가 유지된다.

### Phase 2. RabbitMQ / outbox / listener 제거

- `RabbitMQConfig`, `RabbitOutboxPublisher`, studio outbox factory/service, studio Rabbit listeners를 제거한다.
- RabbitMQ bean이 사라져도 `project` Temporal 경로가 독립적으로 부팅되는지 확인한다.
- project keep 경로에 필요한 비동기 통신은 Temporal gateway만 사용하게 정리한다.

완료 기준:

- Spring main source에서 `org.springframework.amqp`와 `com.rabbitmq` 참조가 제거된다.
- `studio.work.queue`, `python.internal.status.queue`, `studio.exchange` 문자열이 docs 제외 runtime code에서 사라진다.

### Phase 3. Celery worker subtree 제거

- `worker/**` 전체와 그에 연결된 테스트/운영 스크립트를 제거한다.
- README, local runbook, deploy 문서에서 Celery worker bring-up/SSH tunnel/RabbitMQ 운영 절차를 삭제한다.
- 필요 시 `bukae-ai` 저장소 문서 링크를 backend repo docs에 연결해 새 운영 경로를 안내한다.

완료 기준:

- repo에서 Celery worker entrypoint와 worker test suite가 제거된다.
- backend repo는 Python worker를 내장하지 않는다는 사실이 문서/구조에 반영된다.

### Phase 4. Config / deploy / local stack 정리

- `application.properties`에서 RabbitMQ 계열 설정을 제거한다.
- `docker-compose.yml`에서 `rabbitmq`, `worker-heavy`, `worker-light` 서비스를 제거하거나, project-only 개발 스택으로 재구성한다.
- backend 로컬 실행 문서를 `api-server` + external Temporal + external `bukae-ai` 기준으로 바꾼다.
- 배포 시크릿과 환경 변수 목록에서 RabbitMQ/Celery/commerce 키를 제거한다.

완료 기준:

- 신규 배포 문서가 project-only runtime을 설명한다.
- local/dev/prod env 표가 Temporal 중심으로 단순화된다.

### Phase 5. DB migration과 데이터 정리

- 기존 `V1`-`V13` 파일은 수정하지 않는다.
- 운영 전 DB 초기화 가능 전제에 따라 단일 forward-only migration으로 legacy table drop을 수행한다.
- 추가 migration:
  - `V14__drop_legacy_worker_studio_commerce_tables.sql`

우선 보존 대상:

- `projects`
- `benchmark_submissions`
- `benchmark_assets`
- `benchmark_analyses`
- `intake_submissions`
- `product_fact_sheets`
- `planning_sessions`
- `planning_messages`
- `brief_versions`
- `generation_requests`
- `generated_artifacts`
- `project_views`
- `benchmark_analysis_views`
- `planning_views`
- `brief_views`
- `generation_views`
- `project_events`
- `human_approvals`
- `prompt_audit_records`
- `refresh_tokens`

우선 drop 후보:

- `studio_jobs`
- `videos`
- `video_posts`
- `video_counters`
- commerce/mall 관련 테이블과 constraint
  - exact table name은 live schema 또는 source 재확인 후 확정
  - `UserController` mall-config path와 결합된 테이블은 user core와 분리해서 처리

DB 절차:

1. code deploy에서 legacy write path를 제거한다.
2. `V14`가 `IF EXISTS ... CASCADE`로 old schema residue를 정리한다.
3. 운영 전 환경에서는 필요 시 DB를 drop/create 해도 동일한 최종 schema로 수렴한다.

### Phase 6. Docs / contract / release cleanup

- project-only runtime 기준으로 `README.md`, `ARCHITECTURE.md`, `docs/index.md`, relevant product docs를 정리한다.
- Swagger와 generated docs에서 retire된 endpoint를 제거한다.
- completed plan 또는 changelog에 제거 범위와 migration sequence를 기록한다.

완료 기준:

- backend 문서가 더 이상 RabbitMQ/Celery/studio/video/commerce worker를 현재 경로처럼 설명하지 않는다.
- frontend와 backend 팀이 동일한 project contract 문서를 보고 작업할 수 있다.

## Frontend Contract Impact

### 유지해야 하는 것

- project workflow endpoint는 유지한다.
  - `POST /api/v1/projects/{projectId}/benchmark`
  - `GET /api/v1/projects/{projectId}/benchmark-analysis`
  - `GET /api/v1/projects/{projectId}/planning`
  - `POST /api/v1/projects/{projectId}/planning/messages`
  - brief / generation 관련 `project` endpoint 전체
- `docs/product/frontend-api-contract.md`와 `docs/architecture/ai-backend-contracts.md`를 canonical contract로 유지한다.
- frontend가 기대하는 `PlanningResponse`, `BriefDetailResponse`, `GenerationResponse`, failure surface는 shape 변경 없이 유지한다.

### 제거 또는 별도 공지해야 하는 것

- studio/video/commerce endpoint는 active frontend consumer가 없음을 확인한 뒤 제거한다.
- 만약 consumer가 남아 있으면, code delete 직전 한 릴리스 동안 `410 Gone` 또는 명시적 deprecation notice를 둘지 결정한다.
- `mall-config` endpoint는 user core와 같은 controller에 묶여 있으므로, frontend 사용 여부를 먼저 확인한 뒤 분리/삭제 순서를 정한다.

### 호환성 위험

- legacy endpoint를 project frontend가 우회적으로 호출하고 있으면, 이번 refactor는 backend compile 성공과 별개로 사용자 흐름을 깨뜨릴 수 있다.
- 따라서 route inventory와 frontend grep 결과가 없으면 삭제 phase로 넘어가지 않는다.

## DB Migration Approach

- Flyway migration은 forward-only로 추가한다. 기존 migration 수정 금지.
- destructive drop은 code path 제거와 같은 배포에 넣지 않는다.
- 정확한 table 목록은 source + live DB 둘 다 맞춰본 뒤 확정한다.
- `project_*`, planning/brief/generation projection, audit, auth/session 테이블은 keep 대상으로 분리한다.
- `studio_jobs`, `videos`, `video_posts`, `video_counters`, mall/commerce 보조 테이블은 archive 후 drop 후보로 묶는다.
- data export가 필요한 경우 SQL dump 또는 storage snapshot을 남기고 migration ticket에 artifact 경로를 기록한다.

## Env / Deploy Cleanup

정리 대상 env 계열:

- RabbitMQ / Celery
  - `RABBITMQ_HOST`
  - `RABBITMQ_PORT`
  - `RABBITMQ_DEFAULT_USER`
  - `RABBITMQ_DEFAULT_PASS`
  - `RABBITMQ_EXCHANGE_NAME`
  - `RABBITMQ_WORK_QUEUE_NAME`
  - `RABBITMQ_WORK_ROUTING_KEY`
  - `RABBITMQ_STATUS_QUEUE_NAME`
  - `RABBITMQ_STATUS_ROUTING_KEY`
  - `SPRING_RABBITMQ_HOST`
  - `SPRING_RABBITMQ_PORT`
  - `SPRING_RABBITMQ_USERNAME`
  - `SPRING_RABBITMQ_PASSWORD`
  - `SPRING_RABBITMQ_VIRTUAL_HOST`
  - `AMQP_URL`
- worker-only deploy assets
  - `worker/scripts/deploy_workers_with_tunnel.sh`
  - `worker/scripts/run_gpu.sh`
  - `worker/scripts/run_gpu_with_mq_tunnel.sh`
  - `worker/scripts/status_workers.sh`
  - `worker/scripts/stop_workers.sh`
  - `worker/scripts/tail_worker_logs.sh`
- local stack
  - `docker-compose.yml`의 `rabbitmq`, `worker-heavy`, `worker-light`

유지/재정리 대상 env 계열:

- `APP_TEMPORAL_ENABLED`
- `APP_TEMPORAL_TARGET`
- `APP_TEMPORAL_NAMESPACE`
- `APP_TEMPORAL_PROJECT_TASK_QUEUE`
- `APP_TEMPORAL_PROJECT_PERSISTENCE_TASK_QUEUE`
- `APP_TEMPORAL_PROJECT_WORKFLOW_ID_PREFIX`
- database/auth/oauth/storage 관련 실제 project consumer 키

## Validation Commands

문서/계약 최소 검증:

```bash
python3 scripts/check_agent_docs.py
python3 scripts/check_project_contracts.py
```

backend test baseline:

```bash
cd api-server
./gradlew test
```

legacy path 제거 확인용 grep:

```bash
rg -n "studio\\.work|python\\.internal\\.status|celery|rabbitmq" api-server/src/main/java api-server/src/test/java
rg -n "/api/v1/studio|/api/v1/videos|/api/v1/products|/api/v1/product|/api/v1/affiliate/coupang|/me/mall-configs" api-server/src/main/java
test ! -d worker
```

project keep path 회귀 확인:

```bash
rg -n "ProjectWorkflow|project-lifecycle|project-persistence|TemporalWorkflowGateway" api-server/src/main/java/com/java/bukae/project
```

운영 전 smoke checklist:

- project create -> benchmark -> planning -> brief -> generation API가 정상적으로 이어진다.
- `APP_TEMPORAL_ENABLED=true` 환경에서 backend가 `bukae-ai`와 연결된 Temporal 경로로만 동작한다.
- startup/logs에 RabbitMQ listener/queue 선언 흔적이 남지 않는다.

## Rollback Notes

- 이번 작업은 운영 전 DB 초기화 가능 전제로 설계했다.
- 배포 실패 시 source rollback은 가능하지만, `V14`가 적용된 DB는 legacy table을 복원하지 않는다.
- legacy table 데이터 보존이 필요해지는 순간에는 배포 전 snapshot을 먼저 남겨야 한다.
- safest rollout 순서:
  1. project workflow 회귀 검증
  2. code delete + Rabbit/Celery 제거 배포
  3. `bukae-ai` Temporal worker 연동 smoke
  4. frontend retired endpoint 호출 여부 확인

## 완료 정의

- backend repo에서 legacy studio/video/commerce/Celery/RabbitMQ runtime 경로가 제거된다.
- `project` Temporal workflow와 `bukae-ai` 연동만 남는다.
- frontend contract는 project flow 기준으로 유지되고, retire된 endpoint는 문서와 코드에서 모두 사라진다.
- deploy/env/docs/test surface가 새 구조를 정확히 설명한다.
