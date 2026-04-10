# Runtime Contract

## 문서 목적

- backend가 하네스에 대해 어떤 API, projection, artifact contract를 제공해야 하는지 정의한다.

## 검증 대상

- project lifecycle API
- planning projection API
- brief approval / revision API
- generation API
- failure surface API

## runtime boundary

- write path
  - controller -> service -> workflow signal
- read path
  - projection / response DTO
- test surface
  - `agent-test-*` 정적 페이지

## 단계별 contract

### 1. URL 입력 및 멀티모달 분석

- API
  - `POST /projects`
  - `POST /projects/{id}/benchmark`
  - `GET /projects/{id}/benchmark-analysis`
- observable
  - `BenchmarkAnalysisResponse`
  - `projectStatus`
  - `currentStep`

### 2. 고정 입력 수집

- API
  - `POST /projects/{id}/category`
  - `POST /projects/{id}/intake`
- observable
  - `IntakeResponse`
  - `ProjectDetailResponse.category`

### 3. 슬롯 인터뷰

- API
  - `GET /projects/{id}/planning`
  - `POST /projects/{id}/planning/messages`
  - `POST /projects/{id}/planning/refresh-options`
- observable
  - `PlanningResponse.candidateAngles`
  - `PlanningResponse.decisionCards`
  - `PlanningResponse.clarifyingQuestions`
  - `PlanningResponse.readyForApproval`

### 4. 기획안 승인 / 보정

- API
  - `GET /projects/{id}/briefs`
  - `POST /projects/{id}/briefs/{briefVersionId}/approve`
  - `POST /projects/{id}/briefs/{briefVersionId}/revise`

### 5. 산출물 생성

- API
  - `POST /projects/{id}/generations`
  - `GET /projects/{id}/generations/{generationRequestId}`
  - `GET /projects/{id}/generations/{generationRequestId}/artifacts/{artifactType}`

## 현재 구현 주의점

- generation direct edit API는 없고 revision + regenerate 경로가 표준이다.
- planning 응답은 새 문서 용어보다 현재 DTO 필드명을 유지하고 있다.
