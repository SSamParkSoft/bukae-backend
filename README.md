# BUKAE Backend

BUKAE Backend는 `project` 제작 플로우와 공통 API 인프라를 관리합니다.

- `project`: benchmark 분석, category, intake, planning, brief, generation
- `api-server`: 인증, 프로젝트 생명주기, Temporal gateway, projection, 상태 조회, 운영 지표
- `bukae-ai`: Temporal `project-lifecycle` / `project-persistence` queue를 처리하는 외부 AI runtime

이 저장소는 Spring API 서버와 project persistence/projection 계층만 포함합니다. legacy Celery/RabbitMQ worker, studio renderer, commerce search 경로는 retired 상태이며, AI 실행부는 `bukae-ai` 저장소의 Temporal worker가 담당합니다.

## 구성

- `api-server`
  - Spring Boot 3.5.14 / Java 21
  - 인증, project lifecycle, Temporal signal dispatch, 상태 조회, projection, 운영 지표 담당
- `docker-compose.yml`
  - 로컬 API 서버 실행용

## 현재 핵심 흐름

- 클라이언트가 `POST /api/v1/projects`로 프로젝트를 생성한다.
- benchmark 분석, intake, planning 단계를 순서대로 진행한다.
- planning 결과를 기준으로 `brief version`과 generation 요청을 관리한다.
- guide/script/artifact는 프로젝트 단위로 조회 및 갱신된다.
- AI 분석/기획/생성은 backend가 직접 실행하지 않고 Temporal signal/activity 계약으로 `bukae-ai`에 위임한다.

## 주요 디렉터리

- `api-server/src/main/java/com/java/bukae/project`
  - Project 도메인, planning/brief/generation API, projection/view 모델
- `api-server/src/main/java/com/java/bukae/project/workflow`
  - Temporal gateway, signal/activity contract, persistence worker bootstrap
- `api-server/src/main/java/com/java/bukae/project/runtime`
  - `bukae-ai` runtime 결과와 progress를 project projection에 반영하는 내부 서비스

## 로컬 실행

### API 서버

작업 디렉터리: `bukae-backend/api-server`

```bash
./gradlew bootRun
```

### 로컬 API 스택

작업 디렉터리: `bukae-backend`

```bash
docker compose up --build
```

## 테스트

### API 서버

작업 디렉터리: `bukae-backend/api-server`

```bash
./gradlew test
```

## 운영 포인트

- `project` 플로우는 프로젝트 상태와 brief/generation 산출물을 별도 테이블로 관리합니다.
- Temporal이 project workflow의 durable execution을 담당합니다.
- `bukae-ai` worker가 실행 중이어야 benchmark/intake/planning/generation activity가 완료됩니다.
- 결과 파일은 Supabase Storage URL 기준으로 관리합니다.
- 인증은 JWT 기반입니다.

## 관련 문서

- 문서 지도: `docs/index.md`
- 아키텍처 진입점: `ARCHITECTURE.md`
- workflow lifecycle: `docs/architecture/workflow-lifecycle.md`
- backend-AI 계약: `docs/architecture/ai-backend-contracts.md`
- 코딩/작업 규칙: `AGENTS.md`
