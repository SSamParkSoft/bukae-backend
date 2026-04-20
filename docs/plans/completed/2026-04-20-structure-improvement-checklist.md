# Structure Improvement Checklist

이 문서는 `bukae-backend` / `bukae-ai` 전반의 구조 개선 작업을 추적하는 체크리스트다.

Status: completed
Completed at: 2026-04-20

## 완료 요약

- frontend harness immediate cleanup을 완료했다.
- backend controller / runtime context / response assembly 책임을 분리했다.
- AI worker platform 구조 기준을 문서화했다.
- 네이밍 컨벤션과 문서 canonical map을 정리했다.
- Java / AI / UI smoke 테스트 구조와 최소 검증 세트를 문서화했다.

## 1. 즉시 정리

- [x] `agent-test-modern-ui.js`를 기능 단위로 분리한다.
- [x] `agent-test-modern-ui.css`를 레이아웃, 공통 컴포넌트, 페이지별 스타일로 분리한다.
- [x] `agent-test-*` 네이밍을 계속 제품 UI로 쓸지, 테스트 하네스로 남길지 결정한다.
- [ ] 제품 UI로 쓸 경우 `agent-test` 대신 제품성 있는 이름으로 변경한다.
  - 현재는 보류. `agent-test`를 하네스 이름으로 유지하기로 결정했기 때문에 제품 전용 frontend surface가 생길 때 다시 판단한다.
- [x] `/` 진입 시 테스트 하네스처럼 보이는 라우팅 구조를 정리한다.
- [x] `tests/ui`가 제품 QA용인지 하네스 검증용인지 문서에 명확히 적는다.

## 2. 백엔드 구조

- [x] `ProjectRuntimeInternalService` 책임을 목록화한다.
- [x] benchmark context 조립 로직을 별도 클래스로 분리한다.
- [x] planning context 조립 로직을 별도 클래스로 분리한다.
- [x] generation context 조립 로직을 별도 클래스로 분리한다.
- [x] timeline/view response 조립 로직을 별도 클래스로 분리한다.
- [x] `ProjectWorkflowController`가 너무 많은 단계를 들고 있는지 점검한다.
- [x] 필요하면 `ProjectBenchmarkController`, `ProjectIntakeController`, `ProjectPlanningController`로 분리한다.
- [x] `project/dto/internal`과 `project/workflow/dto`의 역할 차이를 문서화한다.
- [x] 신규 DTO는 public API DTO와 Temporal/internal DTO를 섞지 않는다.
  - `project/dto`, `project/dto/internal`, `project/workflow/dto`에 package-level 규칙 문서를 추가했다.

## 3. AI 워커 구조

- [x] `src/platform` 안의 파일별 책임을 표로 정리한다.
- [x] platform의 공식 역할을 `Temporal/API runtime orchestration`으로 제한한다.
- [x] benchmark 관련 파일을 `platform/benchmark` 후보로 묶는다.
- [x] planning 관련 파일을 `platform/planning` 후보로 묶는다.
- [x] generation 관련 파일을 `platform/generation` 후보로 묶는다.
- [x] contracts 관련 파일을 `platform/contracts` 후보로 묶는다.
- [x] evaluation 관련 파일이 제품 계약인지 QA 전용인지 구분한다.
- [x] `planning_llm_engine.py`의 stage별 책임을 분해한다.
- [x] `pt1_question_engine.py`와 `slot_readiness.py`의 경계를 명확히 한다.
- [x] `runtime_logic.py`처럼 의미가 넓은 파일명을 더 구체적으로 바꿀 후보를 정리한다.
  - 기준 문서: `bukae-ai/docs/architecture/platform-structure.md`

## 4. 네이밍 컨벤션

- [x] `agent-test`, `evaluation`, `harness`, `runtime` 용어의 의미를 정의한다.
- [x] 제품 API/화면에 노출되는 이름과 내부 QA 용어를 분리한다.
- [x] Java 패키지명 `com.java.bukae`는 MVP 이후 변경 대상으로 등록한다.
- [x] 신규 migration은 현재 제품 도메인 용어로 작성한다.
  - 기존 Flyway migration 파일명은 변경하지 않고, 이후 migration부터 현재 제품 도메인 용어만 사용한다.
- [x] 실험성 파일명에 `prototype`, `test`, `agent` 같은 과거 용어가 남는지 점검한다.
  - `worker/scripts/prototype_spin.py`가 후속 정리 후보로 남아 있다.
  - 기존 Flyway migration 명칭은 히스토리 보존 때문에 유지한다.

## 5. 문서 정리

- [x] `docs/index.md`를 최상위 canonical map으로 지정한다.
- [x] 루트 `ARCHITECTURE.md`는 상세 문서가 아니라 진입점으로 축소한다.
- [x] `TEMPORAL_WORKFLOW_SPEC.md`와 `docs/architecture/workflow-lifecycle.md` 중 기준 문서를 정한다.
  - 백엔드 루트에는 `TEMPORAL_WORKFLOW_SPEC.md`가 없으며, 기준 문서는 `docs/architecture/workflow-lifecycle.md`다.
- [x] `PROJECT_SERVICE_ONBOARDING.md`와 `docs/architecture/*`의 중복 내용을 정리한다.
  - 백엔드 루트에는 `PROJECT_SERVICE_ONBOARDING.md`가 없으며, onboarding 성격의 내용은 `ARCHITECTURE.md`와 `docs/index.md`에서 기준 문서로 연결한다.
- [x] 하네스 문서는 제품 플로우 문서와 분리한다.
  - 하네스 문서는 `docs/harness/*`와 `docs/architecture/agent-test-runtime.md`, 제품 플로우는 `docs/product/*`를 기준으로 분리한다.
- [x] 삭제된 경로나 레거시 프로세스 언급이 `README`에 남아있는지 점검한다.

## 6. 테스트 구조

- [x] Java 단위 테스트와 journey/integration 테스트를 패키지상 분리한다.
- [x] `ProjectAgentTestJourneyControllerTest`를 controller 테스트가 아니라 journey/integration 테스트로 재분류한다.
- [x] AI 테스트를 `unit`, `runtime`, `contracts`, `workflow`, `prompt` 기준으로 분류할지 결정한다.
- [x] UI smoke test가 어떤 정적 파일을 기준으로 검증하는지 문서화한다.
- [x] 계약 변경 시 반드시 돌릴 최소 테스트 세트를 명확히 한다.
  - 기준 문서: `docs/quality/test-structure.md`

## 7. 나중에 할 일

- [ ] `com.java.bukae`를 `com.bukae` 또는 `com.bukae.api`로 변경한다.
- [ ] 백엔드 repo 안의 Python worker를 계속 둘지 별도 서비스로 분리할지 결정한다.
- [ ] AI platform 패키지를 실제 하위 패키지로 이동한다.
- [ ] 하네스 UI를 Spring static resource에서 별도 `frontend/harness` module로 분리한다.
- [ ] 오래된 Flyway migration 명칭은 변경하지 않고, 이후 migration부터 현재 용어만 사용한다.
