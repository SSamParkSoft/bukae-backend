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

## 정적 QA 하네스 상태

- Spring `api-server/src/main/resources/static`에 있던 정적 QA 하네스는 제거됐다.
- 제품 화면은 별도 프론트엔드 surface에서 관리하고, backend 저장소는 API / projection / workflow contract를 담당한다.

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
- benchmark analysis, intake submission, product fact sheet, planning session, latest brief, latest generation feedback를 읽는다.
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

- `ProjectIntakeController`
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

- 외부 public API contract다. 현재 HTTP controller가 직접 받고 응답하는 shape다.
- 같은 계약을 사용하는 MCP adapter도 기존 정의를 현재 위치에서 재사용할 수 있다. MCP 추가를 위한 DTO 이동·복제는 필요하지 않다.
- Swagger / frontend contract 기준은 여기다. 전송 방식별 입력 차이·오류 포장·필드 선택은 각 adapter가 담당한다.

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
  - public API contract; HTTP와 같은 계약의 MCP adapter가 재사용 가능한 경계

- 신규 DTO는 이 세 층을 섞지 않는 것을 기본 원칙으로 둔다.

## MCP adapter 추가 시 배치 기준

MCP는 기존 HTTP API 옆의 별도 진입 adapter다. `app.mcp.enabled`와 `app.mcp.auth.enabled`는 기본 `false`다. 전송만 켜서는 접근할 수 없으며, 인증까지 활성화하려면 고정 issuer/resource·지속 보관 키·사전 등록 client·DB schema가 필요하다. 기존 웹 JWT·쿠키로 MCP를 사용할 수 없다. 전송과 인증이 모두 활성화되면 분석·인사이트 목록/상세 조회 4종을 등록한다. 생성·artifact 이용 도구는 등록하지 않는다.

- SDK는 `mcp-core`/`mcp-json-jackson2` 2.1.0의 stateless Servlet 전송을 사용해 Boot 3 MVC·Jackson 2를 유지한다. 전송 본문은 64 KiB로 제한하며 기본 Host는 localhost/127.0.0.1, Origin allowlist는 비어 있다. 공개 Host는 배포 설정으로 명시한다. `Mcp-Session-Id`는 로그인이나 사용자 식별 수단이 아니다.
- schema 생성기는 victools 4.38.0의 Jackson/Jakarta 모듈을 사용한다. schema만으로 `@NotBlank` 공백·소유권·관계 조건이 검증되지는 않는다. 각 도구는 기존 DTO의 Bean Validation과 service 검사를 명시적으로 실행해야 한다. Java 정규식과 JSON Schema 정규식 호환이 확인되지 않아 `@Pattern`의 자동 광고는 켜지 않는다.
- `McpProtocolTest`는 격리된 테스트 서버에서만 SDK client 초기화·인증 OFF 구성의 빈 도구 목록·DTO schema·기존 공개 fixture를 확인한다. 테스트용 probe는 운영 등록에 포함하지 않는다. 공개 JSON Schema bundle은 기존 테스트 fixture 위치와 digest를 유지하며 runtime에서 읽지 않는다.

인증과 제품 연결의 책임은 다음처럼 나눈다.

- `config/McpAuthorizationServerConfig`는 Spring Authorization Server의 표준 endpoint·발급 정책·서명 키를, `config/McpBrowserSecurityConfig`는 짧은 로그인/동의 브라우저 경계를 조립한다. 기존 Google 로그인 handler에는 검증된 MCP flow의 고정 복귀 분기만 둔다.
- `security/mcp`는 OAuth 저장 adapter·credential 암호화·code/refresh 재사용 방어·브라우저 flow·MCP 요청 인증을 담당한다. 표준 SAS provider를 재사용하며 OAuth protocol을 제품 service에 넣지 않는다.
- `security/mcp/McpRequestLimitFilter`는 명시적으로 Security보다 앞에 등록하며 전용 MCP/OAuth 경로의 IP bucket을 검사한다. 기존 전역 웹 필터는 유지하고 원본 forwarded header를 신뢰하지 않는다. `project/mcp/McpReadLimits`는 네 조회 도구가 공유하는 사용자별 token bucket과 프로세스 callback 동시성 한도를 소유한다. 검증 후 실제 서비스 호출에만 permit을 잡고 예외에서도 반환한다.
- `user/{entity,repository,service}/auth/McpConnection*`는 사용자 연결·소유권·승인 family·철회를 관리한다. `user/controller/McpConnectionController`와 `user/dto/auth/McpConnectionsResponse`는 기존 웹 인증으로 연결 목록과 해제를 제공한다. 연결 서비스는 MCP SDK나 SAS 타입에 의존하지 않는다.
- refresh는 발급/회전 시점부터 7일이며 연결 만료도 현재 refresh에 맞춰 갱신한다. 최초 연결 기준 최대 수명은 없다. `security/mcp/McpCredentialCleanupService`는 종료된 grant와 불필요한 credential 기록을 잠금·재검사 후 정리하며, 사용 중인 family의 replay 근거와 안정적인 연결 ID는 유지한다. 전용 scheduler는 인증 ON에서만 생성되고 기존 웹 토큰 정리와 실행기를 공유하지 않는다.
- 각 MCP HTTP 요청에서 검증한 user/client/connection/family/scopes는 불변 `McpRequestPrincipal`로 만들어 SDK request context로 전달한다. 비동기 경계에서 security thread-local이 유지된다고 가정하지 않는다. 현재 DB 연결·계정 상태를 매번 확인하므로 철회는 다음 요청부터 적용된다.
- SQL·키·설치별 client 준비와 OFF 복구 절차는 [MCP OAuth 운영 준비](../operations/mcp-oauth.md)에 둔다. 실제 외부 AI 앱 연결 검증과 운영 배포는 별도 단계다.

조회 도구와 후속 생성 도구는 아래 배치 기준을 따른다.

- 도구 진입점은 `project/mcp`, 등록·전송 설정은 `config/McpConfig.java`, MCP 인증 처리는 `security/mcp`에 둔다. 기존 `project/controller`는 HTTP 진입점으로 유지한다.
- `project/mcp`는 기존 `project/dto/request|response`, `project/ideation`, `project/service`, `project/admission`을 참조한다. 서비스가 MCP SDK/adapter를 참조하거나 adapter가 HTTP controller·repository를 직접 호출하지 않는다.
- DTO 제약·검증기·공개 mapper를 재사용하되, 입력 파싱과 검증 실행은 각 adapter가 책임진다. HTTP의 `@Valid`가 MCP에서도 자동 실행된다고 가정하지 않는다.
- `ReferenceAnalysisTools`와 `ReferenceIdeationTools`는 검증된 request context에서 userId와 `reference:read`를 확인하고 기존 조회 service를 호출한다. 사용자 입력으로 userId를 받지 않는다. 조회 전용 도구는 admission·workflow·artifact 이용 기록을 호출하지 않는다.
- `McpReadToolSupport`는 MCP 입력 schema/엄격한 타입·Bean Validation, 안전한 공개 오류, 응답 크기 제한 및 공유 조회 한도 적용을 담당하는 package-private helper다. SDK의 protocol/schema 거부는 표준 MCP 응답을 유지하고, adapter 검증·업무 오류는 `{code,message,retryable}`로 반환한다. HTTP DTO·업무 검증을 복제하거나 공통 상위 service를 만들지 않는다. 상세 결과의 공개 section 선택은 adapter 책임이다.
- 상세 분석 section은 `videoSummary`, `transcriptSegments`, `scenes`, `frameworkStages`, 인사이트는 `ideas`다. 공개 응답의 상태·실패·artifact 가용성 의미를 유지한다. 목록은 기존 DTO에 있는 metadata만 제공하므로 분석 URL은 상세에서 조회하며 인사이트 제목을 임의 생성하지 않는다.
- 결과는 structured envelope와 같은 JSON text를 함께 반환한다. structured envelope는 UTF-8 24 KiB, 전체 CallToolResult는 64 KiB 이내다. 큰 section은 통째로 생략하고 `partial`·`omittedSections`·`truncatedPaths`·`nextRetrieval`로 축소 조회 또는 웹 조회 방법을 표시한다. metadata 자체가 너무 크면 안전한 오류를 반환한다. 내부 payload/비공개 필드나 prompt/PDF 접근 경로를 추가하지 않는다.
- 생성 adapter는 비트랜잭션 경계에서 기존 `PublicAdmissionCoordinator`를 거쳐 service를 호출한다. coordinator는 활성 트랜잭션을 금지하므로 기존 `@Transactional` 생성 service 안으로 옮기지 않는다.
- 같은 구성요소를 호출하는 코드 몇 줄을 합치기 위한 공통 facade나 전체 패키지 이동을 선행하지 않는다. 실제 정책 조립이 복잡해지거나 누락이 반복될 때 해당 범위만 다시 판단한다.
- 내부 workflow/runtime DTO 및 entity는 공개 계약으로 노출하지 않는다. 새 패키지·클래스는 해당 기능 구현 단계에 필요한 것만 만든다.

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
