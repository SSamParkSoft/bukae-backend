# Project Backend Structure

## 목적

- `project` backend 패키지의 현재 책임 경계를 명확히 적는다.
- `ProjectRuntimeInternalService`, benchmark/intake/planning controller 경계, DTO 계층이 어디까지를 담당하는지 정리한다.
- 이후 benchmark/planning/generation/timeline 조립 로직 분리를 위한 기준 문서로 사용한다.

## 현재 패키지 지형

- `project/controller`
  - public HTTP entrypoint
- `project/service`
  - public API use case
  - response assembler를 통해 public response shaping을 orchestration과 분리
- `project/runtime`
  - Temporal persistence activity가 사용하는 내부 orchestration / projection update
- `project/workflow`
  - Temporal gateway, workflow, worker startup, signal DTO
- `project/dto/request`, `project/dto/response`
  - public API contract
- `project/dto/internal`
  - runtime internal contract
- `project/workflow/dto`
  - workflow signal/start contract

## 즉시 정리 섹션 상태 메모

- 구조 개선 체크리스트의 1-4 `제품 UI로 쓸 경우 agent-test 대신 제품성 있는 이름으로 변경한다`는 현재 결정 기준상 보류다.
- 이유:
  - `agent-test`는 제품 브랜딩이 아니라 하네스 이름으로 유지하기로 결정했다.
  - 따라서 rename 작업은 지금 당장 수행할 항목이 아니라 제품 전용 frontend module이 생길 때 다시 판단할 항목이다.

## ProjectRuntimeInternalService 책임 목록

현재 클래스: [ProjectRuntimeInternalService.java](/Users/sehyeon/bukae/bukae-backend/api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java)

### public method 기준 책임

1. `getBenchmarkExecutionContext`
- 최신 benchmark submission을 읽어 Temporal AI worker가 사용할 benchmark execution context를 조립한다.

2. `completeBenchmarkAnalysis`
- benchmark analysis entity 저장
- benchmark analysis view 갱신
- benchmark submission status 갱신
- project / project view 상태 전이
- project event 적재

3. `getPlanningExecutionContext`
- benchmark analysis, reference selection, intake submission, product fact sheet, planning session, latest brief, latest generation feedback를 읽는다.
- worker가 planning에 사용할 giant context payload를 조립한다.
- planning message transcript를 UI/worker 친화적 map 형태로 변환한다.

4. `upsertPlanningResult`
- planning session upsert
- planning message 저장
- planning view 갱신
- brief version upsert
- brief view 갱신
- project / project view 상태 전이
- project event 적재

5. `getGenerationExecutionContext`
- generation request, brief version, benchmark analysis, product fact sheet, planning view를 읽는다.
- generation worker용 context payload를 조립한다.

6. `completeGeneration`
- guide/script artifact 생성 및 저장
- generation request status 갱신
- generation view 갱신
- project / project view 상태 전이
- project event 적재

7. `recordProjectFailure`
- source별 failure 상태를 project / planning / generation view에 반영한다.
- project event를 failure category 기준으로 적재한다.

### private helper 기준 숨은 책임

- `resolvePlanningSession`
  - planning session 생성 정책까지 들고 있다.
- `upsertBriefVersion`
  - brief draft lifecycle 정책을 runtime service 안에서 결정한다.
- `buildLatestGenerationFeedback`
  - planning context에 넣기 위한 generation feedback view-model 조립까지 수행한다.
- `buildArtifactManifest`
  - generation artifact 응답용 manifest shape를 만든다.

## ProjectRuntimeInternalService 평가

### 장점

- Temporal persistence activity가 필요한 읽기/쓰기 경로가 한 클래스에 모여 있어 현재 MVP에서는 추적이 쉽다.
- benchmark/planning/generation 완료 시 projection 갱신 규칙이 한 곳에 있어 상태 전이 규칙을 찾기 쉽다.

### 문제점

- execution context assembler와 projection persister가 같은 클래스에 섞여 있다.
- planning context 조립이 특히 무겁다. 이 메서드는 read model 조립, transcript normalization, generation feedback 요약까지 동시에 수행한다.
- generation feedback와 artifact manifest 같은 “view shaping” 책임이 runtime service 안에 들어와 있다.
- failure 처리도 planning/generation source별 분기가 함께 있어 변경 영향 범위가 크다.

### 현재 결론

- 클래스가 당장 기능 고장 상태는 아니지만, 책임 밀도가 높고 stage별 변경이 한 파일로 집중된다.
- 체크리스트 기준으로는 분리 대상이 맞다.

## 권장 분리 방향

### 1차 분리 대상

- `BenchmarkExecutionContextAssembler`
  - `getBenchmarkExecutionContext`의 read-side 조립만 담당
- `BenchmarkAnalysisPersistenceService`
  - `completeBenchmarkAnalysis`의 write-side 반영만 담당

- `PlanningExecutionContextAssembler`
  - `getPlanningExecutionContext` 분리
  - transcript normalization, intake context shaping, latest generation feedback shaping을 이 계층으로 이동
- `PlanningResultPersistenceService`
  - `upsertPlanningResult` 분리

- `GenerationExecutionContextAssembler`
  - `getGenerationExecutionContext` 분리
- `GenerationResultPersistenceService`
  - `completeGeneration` 분리

- `ProjectFailurePersistenceService`
  - `recordProjectFailure` 분리

### 2차 분리 대상

- `GenerationFeedbackAssembler`
  - 현재 `buildLatestGenerationFeedback`에 들어 있는 planning-side generation feedback 요약 책임 이동
- `ArtifactManifestAssembler`
  - artifact manifest shaping 분리

## Benchmark / Intake / Planning Controller 점검

### 현재 엔드포인트 범위

- benchmark submit / read
- reference selection
- category selection
- intake submit / read
- planning read
- planning message submit
- planning refresh

### 평가

- 라인 수 기준으로는 아주 큰 controller는 아니다.
- 하지만 benchmark, intake, planning이 모두 한 controller에 묶여 있어 “workflow 단계별 묶음”과 “도메인별 책임”이 혼합돼 있다.
- 이미 `ProjectBriefController`, `ProjectGenerationController`, `ProjectController`는 분리돼 있으므로, benchmark/intake/planning까지 나누면 구조 일관성이 더 좋아진다.

### 현재 결론

- 기존 단일 workflow controller는 “당장 위험” 수준은 아니었지만, 의미상 혼합도가 높았다.
- 현재는 route를 유지한 채 benchmark/intake/planning controller로 분리했다.

### 현재 분리 결과

- `ProjectBenchmarkController`
  - `/benchmark`
  - `/benchmark-analysis`
  - `/reference-selection`

- `ProjectIntakeController`
  - `/category`
  - `/intake`

- `ProjectPlanningController`
  - `/planning`
  - `/planning/messages`
  - `/planning/refresh-options`

### split 시 주의점

- route path는 유지하고 class만 나눠야 한다.
- 보안/로그/validation 정책이 controller별로 달라지지 않도록 공통 convention을 유지해야 한다.

## DTO 경계 문서화

### `project/dto/request`, `project/dto/response`

- 외부 public API contract다.
- controller가 직접 받고 응답하는 shape다.
- Swagger / frontend contract 기준은 여기다.

### `project/dto/internal`

- Temporal persistence activity와 runtime internal service 사이에서 쓰는 내부 contract다.
- execution context response와 completion/upsert request를 담는다.
- public API에서 직접 재사용하면 안 된다.

### `project/workflow/dto`

- Spring service -> Temporal workflow gateway로 보내는 signal/start payload다.
- workflow 시작, benchmark submit, intake submit, planning message submit 같은 workflow interaction contract를 담는다.
- runtime persistence DTO와 목적이 다르다.

## DTO 경계 결론

- `project/dto/internal`
  - runtime persistence boundary
- `project/workflow/dto`
  - workflow signaling boundary
- `project/dto/request|response`
  - public HTTP boundary

- 신규 DTO는 이 세 층을 섞지 않는 것을 기본 원칙으로 둔다.

## 체크리스트 반영 기준

- 이번 문서로 완료 가능한 항목
  - `ProjectRuntimeInternalService 책임을 목록화한다.`
  - `ProjectWorkflowController가 너무 많은 단계를 들고 있는지 점검한다.`
  - `project/dto/internal`과 `project/workflow/dto`의 역할 차이를 문서화한다.`

- 아직 남겨둘 항목
  - benchmark/planning/generation write-side persistence 분리

## 현재 적용 상태

- `BenchmarkExecutionContextAssembler`를 도입해 `getBenchmarkExecutionContext`의 read-side 조립을 runtime service에서 분리했다.
- `PlanningExecutionContextAssembler`를 도입해 `getPlanningExecutionContext`의 read-side 조립을 runtime service에서 분리했다.
- `GenerationExecutionContextAssembler`를 도입해 `getGenerationExecutionContext`의 read-side 조립을 runtime service에서 분리했다.
- `ProjectResponseAssembler`를 도입해 `ProjectService`의 project detail / timeline response shaping을 service orchestration에서 분리했다.
- write-side persistence (`completeBenchmarkAnalysis`, `upsertPlanningResult`, `completeGeneration`, `recordProjectFailure`)는 아직 runtime service에 남아 있다.
