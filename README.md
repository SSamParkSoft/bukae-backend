# BUKAE Backend

BUKAE Backend는 `project` 제작 플로우와 공통 API 인프라를 관리합니다.

- `project`: benchmark 분석, reference selection, category, intake, planning, brief, generation
- `api-server`: 인증, 프로젝트 생명주기, projection, 상태 조회, SSE, outbox, 운영 지표
- `worker`: 비동기 작업과 결과 반영을 담당하는 백엔드 지원 구성요소

이 저장소는 API 서버와 지원 worker를 함께 포함합니다. `project` 플로우의 AI 실행부는 외부 `bukae-ai`와 연동될 수 있으며, 현재 API 서버 기준 최소 구현은 백엔드 상태 관리와 산출물 생성을 중심으로 정리되어 있습니다.

## 구성

- `api-server`
  - Spring Boot 3.5 / Java 21
  - 인증, project lifecycle, 상태 조회, SSE, outbox, 운영 지표 담당
- `worker`
  - 백엔드 지원 작업과 렌더링 / 비동기 처리 담당
- `docker-compose.yml`
  - 로컬 API 서버와 지원 구성요소 실행용

## 현재 핵심 흐름

- 클라이언트가 `POST /api/v1/projects`로 프로젝트를 생성한다.
- benchmark 분석, reference selection, intake, planning 단계를 순서대로 진행한다.
- planning 결과를 기준으로 `brief version`과 generation 요청을 관리한다.
- guide/script/artifact는 프로젝트 단위로 조회 및 갱신된다.

## 주요 디렉터리

- `api-server/src/main/java/com/java/bukae/project`
  - Project 도메인, planning/brief/generation API, projection/view 모델
- `worker/src/tasks`
  - 비동기 task entrypoint
- `worker/src/services`
  - 렌더링 전략, asset 처리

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

- `project` 플로우는 프로젝트 상태와 brief/generation 산출물을 별도 테이블로 관리합니다.
- 결과 파일은 Supabase Storage URL 기준으로 관리합니다.
- 인증은 JWT 기반입니다.

## 관련 문서

- 문서 지도: `docs/index.md`
- 아키텍처 진입점: `ARCHITECTURE.md`
- workflow lifecycle: `docs/architecture/workflow-lifecycle.md`
- backend-AI 계약: `docs/architecture/ai-backend-contracts.md`
- 하네스 기준: `docs/architecture/agent-test-runtime.md`
- 코딩/작업 규칙: `AGENTS.md`
