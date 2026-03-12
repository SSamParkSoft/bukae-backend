# BUKAE Backend

BUKAE Backend는 두 가지 비동기 영상 흐름을 관리합니다.

- `studio`: 실제 영상 생성/편집 Job을 생성하고 Python worker에 위임
- `agent`: 벤치마크 영상 분석, 인터뷰, 촬영 가이드 생성을 외부 `bukae-ai` GPU 서버와 연동

이 저장소는 API 서버와 렌더링 worker를 함께 포함하지만, `agent` 분석 워커 자체는 별도 GPU 서버에서 운영합니다.

## 구성

- `api-server`
  - Spring Boot 3.5 / Java 21
  - 인증, Job 생성, 상태 조회, SSE, outbox, 운영 지표 담당
- `worker`
  - Celery / Python
  - `AUTO_CREATE_VIDEO_FROM_DATA`, `USER_EDIT_VIDEO` 인코딩 파이프라인 담당
- `docker-compose.yml`
  - 로컬 RabbitMQ, API 서버, worker 실행용

## 현재 핵심 흐름

### 1. Studio 영상 생성/편집

- 클라이언트가 `POST /api/v1/studio/jobs` 호출
- API 서버가 `StudioJob` 저장 후 outbox 메시지 발행
- worker가 `tasks.process_auto_video` 또는 `tasks.process_user_video` 실행
- 상태 메시지가 다시 API 서버로 들어오고 최종 결과 영상 URL이 저장됨

### 2. Agent 분석/가이드 생성

- 클라이언트가 `POST /api/v1/agent/jobs` 호출
- API 서버가 source command를 RabbitMQ로 발행
- 외부 `bukae-ai`가 소싱, 영상 분석, 인터뷰, 가이드/스크립트 생성 수행
- API 서버는 상태를 DB에 기록하고 `GET /api/v1/agent/jobs/{jobId}/events` SSE로 전달

## 주요 디렉터리

- `api-server/src/main/java/com/java/bukae/studio`
  - Studio 도메인, controller/service/outbox, worker 상태 반영
- `api-server/src/main/java/com/java/bukae/agent`
  - Agent API, SSE, workflow state, run journal, acceptance metrics
- `worker/src/tasks`
  - Celery task entrypoint
- `worker/src/services`
  - FFmpeg 조립, 렌더링 전략, asset 처리

## 로컬 실행

### API 서버

작업 디렉터리: `bukae-backend/api-server`

```bash
./gradlew bootRun
```

### 전체 로컬 스택

작업 디렉터리: `bukae-backend`

```bash
docker compose up --build
```

주의:

- `docker-compose.yml`에는 외부 `bukae-ai` 서버가 포함되지 않습니다.
- `agent` 흐름까지 실제로 확인하려면 별도 GPU 서버 또는 로컬 `bukae-ai` 실행이 필요합니다.

## 테스트

### API 서버

작업 디렉터리: `bukae-backend/api-server`

```bash
./gradlew test
```

### Worker

작업 디렉터리: `bukae-backend/worker`

```bash
pytest
```

## 운영 포인트

- SSE는 `agent` 진행 상황 스트리밍 전용입니다.
- Worker 인코딩은 `studio.work.queue` 중심으로 동작합니다.
- 결과 파일은 Supabase Storage URL 기준으로 관리합니다.
- 인증은 JWT 기반이며, 일부 SSE 클라이언트는 query `token`도 허용됩니다.

## 관련 문서

- GPU 수동 배포: `worker/scripts/README_GPU_DEPLOY.md`
- 코딩/작업 규칙: `AGENTS.md`
