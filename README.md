# BUKAE Backend

BUKAE Backend는 두 가지 핵심 흐름을 관리합니다.

- `studio`: 실제 영상 생성/편집 Job을 생성하고 Python worker에 위임
- `project`: 벤치마크 분석, intake, planning, brief, generation 단계를 통해 숏폼 제작 플로우를 관리

이 저장소는 API 서버와 렌더링 worker를 함께 포함합니다. `project` 플로우의 AI 실행부는 외부 `bukae-ai`와 연동될 수 있지만, 현재 API 서버 기준 최소 구현은 백엔드 내부 상태 관리와 산출물 생성을 중심으로 정리되어 있습니다.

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

### 2. Project 제작 플로우

- 클라이언트가 `POST /api/v1/projects`로 프로젝트를 생성
- benchmark 분석, reference selection, intake, planning 단계를 순서대로 진행
- planning 결과를 기준으로 `brief version`과 generation 요청을 관리
- guide/script/artifact는 프로젝트 단위로 조회 및 갱신

## 주요 디렉터리

- `api-server/src/main/java/com/java/bukae/studio`
  - Studio 도메인, controller/service/outbox, worker 상태 반영
- `api-server/src/main/java/com/java/bukae/project`
  - Project 도메인, planning/brief/generation API, projection/view 모델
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
- `project` 플로우의 고도화된 AI 실행 경로까지 확인하려면 별도 `bukae-ai` 환경이 필요할 수 있습니다.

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

- Worker 인코딩은 `studio.work.queue` 중심으로 동작합니다.
- `project` 플로우는 프로젝트 상태와 brief/generation 산출물을 별도 테이블로 관리합니다.
- 결과 파일은 Supabase Storage URL 기준으로 관리합니다.
- 인증은 JWT 기반입니다.

## 관련 문서

- GPU 수동 배포: `worker/scripts/README_GPU_DEPLOY.md`
- 코딩/작업 규칙: `AGENTS.md`
