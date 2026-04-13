# Agent Test Production Plan

이 문서는 `agent-test` 계열 테스트 페이지를 임시 데모가 아닌, 실제 `project` 백엔드 API와 Temporal 흐름을 검증하는 프로덕션급 QA 콘솔로 전환하기 위한 실행 계획이다.

## 현재 반영 상태

- `analysis` 페이지는 benchmark 결과만 담당하도록 분리한다.
- `intake`는 신규 `agent-test-intake.html` 페이지로 분리됐다.
- category 선택은 `agent-test-intake.html`의 기획 설정 단계에서 진행한다.
- `agent-test-intake.html` 접근은 security allowlist에 추가돼 직접 이동이 가능하다.
- 현재 intake는 여전히 `PRODUCT_PROMOTION` 중심이며 category-aware payload 확장은 후속 작업이다.

## 1. 목표

- 브라우저 화면이 실제 `project` API를 호출하고, 응답 DTO와 projection을 그대로 보여주게 만든다.
- `benchmark -> analysis -> planning setup -> planning interview -> brief -> generation` 흐름을 화면에서 끝까지 재현한다.
- Temporal은 브라우저가 직접 호출하지 않고, Spring API가 Temporal gateway를 통해 처리한 결과를 화면에 반영한다.
- 실험용 profile과 session-only 임시 상태는 제거하고, sessionStorage는 현재 project/session 식별자와 last-used form 값만 보관한다.
- 화면 스타일은 유지하되, 데이터 소스만 실제 backend 응답으로 바꾼다.

## 2. 현재 아키텍처 요약

### API 경계

- `POST /api/v1/projects`
  - 프로젝트 생성
- `GET /api/v1/projects/{projectId}`
  - 프로젝트 상태, currentStep, active brief/generation 정보 확인
- `GET /api/v1/projects/{projectId}/timeline`
  - 타임라인 이벤트와 payload 확인
- `POST /api/v1/projects/{projectId}/benchmark`
  - 벤치마크 제출
- `GET /api/v1/projects/{projectId}/benchmark-analysis`
  - 벤치마크 분석 조회
- `POST /api/v1/projects/{projectId}/reference-selection`
  - planning 인터뷰 중 reference 활용 방향을 선택했을 때 제출할 수 있는 선택 API
- `POST /api/v1/projects/{projectId}/category`
  - 콘텐츠 카테고리 선택
- `POST /api/v1/projects/{projectId}/intake`
  - intake 제출
- `GET /api/v1/projects/{projectId}/planning`
  - planning response 조회
- `POST /api/v1/projects/{projectId}/planning/messages`
  - planning message 제출
- `POST /api/v1/projects/{projectId}/planning/refresh-options`
  - planning 옵션 새로고침
- `GET /api/v1/projects/{projectId}/briefs`
  - brief 목록 조회
- `GET /api/v1/projects/{projectId}/briefs/{briefVersionId}`
  - brief 상세 조회
- `POST /api/v1/projects/{projectId}/briefs/{briefVersionId}/approve`
  - brief 승인
- `POST /api/v1/projects/{projectId}/briefs/{briefVersionId}/revise`
  - brief 수정 요청
- `POST /api/v1/projects/{projectId}/generations`
  - generation 요청 생성
- `GET /api/v1/projects/{projectId}/generations/{generationRequestId}`
  - generation 응답 및 artifact preview 조회
- `GET /api/v1/projects/{projectId}/generations/{generationRequestId}/artifacts/{artifactType}`
  - 개별 산출물 조회

### 핵심 DTO

- `BenchmarkAnalysisResponse`
  - `benchmarkProfile`, `benchmarkDna`, `riskReport`, `adaptableElements`, `doNotCopyElements`
- `PlanningResponse`
  - `candidateAngles`, `decisionCards`, `clarifyingQuestions`, `planningArtifacts`, `messages`
- `BriefDetailResponse`
  - `projectBrief`, `adaptationRules`, `riskReport`, `planningSummary`
- `GenerationResponse`
  - `guideUrl`, `scriptUrl`, `guidePreview`, `scriptPreview`, `generationQualityReview`, `variantBundle`, `artifacts`
- `ProjectDetailResponse`
  - `status`, `currentStep`, `activeBriefVersionId`, `activeWorkflowId`, `activeRunId`, `briefStatus`, `generationStatus`, `lastSummary`
- `ProjectTimelineEventResponse`
  - 상태 전이와 이벤트 payload 확인

## 3. 테스트 페이지 역할 재정의

### `agent-test.html`

- 현재 redirect용 진입 페이지를 제거하거나, 최소한 실제 project hub로 바꾼다.
- 역할:
  - 새 project 시작
  - 저장된 project 재개
  - 현재 상태와 timeline 요약 표시
- 허브는 projectId가 없을 때 다음 페이지로 가기 전에 실제 project를 만든다.

### `agent-test-url.html`

- 역할:
  - project 생성
  - benchmark sourceUrl 제출
  - requestedReferencePoints 입력
- 기존 테스트용 라벨은 제거하고, 실제 backend 검증용 form으로 바꾼다.
- submit 후에는 projectId와 benchmarkSubmissionId를 sessionStorage에 저장하고 analysis 화면으로 이동한다.

### `agent-test-analysis.html`

- 역할:
  - benchmark analysis 조회
  - 분석 결과 확인
- 실제 `BenchmarkAnalysisResponse` 필드를 그대로 보여준다.
- analysis 단계에서는 reference dimension이나 제작 category를 받지 않는다.

### `agent-test-intake.html`

- 역할:
  - benchmark 요약 확인
  - 만들 영상의 category와 고정 입력 수집
  - 사용자가 이미 가진 초기 아이디어를 planning seed로 수집
- `analysis` 결과를 바탕으로 다음 단계 입력을 받는다.
- 향후 category-aware form 확장의 기준 페이지다.

### `analysis -> intake` handoff contract

- `analysis` 페이지는 사용자가 intake로 넘어가기 전에 아래 분석 근거를 먼저 읽을 수 있게 보여줘야 한다.
  - `hookSummary`
  - `persuasionStructureSummary`
  - `editPace`
  - `subtitleStyleSummary`
  - `narrationStyleSummary`
  - `adaptableElements`
  - `doNotCopyElements`
- intake 화면은 위 분석 근거를 요약 카드로 다시 보여주고, 사용자가 그다음 고정 입력을 선택하게 해야 한다.
- 즉, intake는 빈 폼이 아니라 `분석 결과를 본 뒤 제약조건을 잠그는 단계`로 다뤄야 한다.
- reference dimension은 이 단계에서 받지 않고, planning 질문 중 자연어 선택지로 수집한다.

### `agent-test-intake` 고정 입력 contract

- 하네스는 planning 전에 아래 입력을 먼저 고정해야 한다.
  - 콘텐츠 카테고리
    - backend canonical enum
      - `PRODUCT_PROMOTION`
      - `REVIEW`
      - `TUTORIAL`
      - `VLOG`
      - `PERSONAL_BRANDING`
      - `VENUE_PROMOTION`
      - `ENTERTAINMENT`
    - UI는 설명 라벨을 다르게 보여줄 수 있다.
    - AI runtime은 아래 alias를 정규화한다.
      - `TUTORIAL` -> `INFORMATION_TUTORIAL`
      - `VLOG` -> `DAILY_VLOG`
      - `VENUE_PROMOTION` -> `EVENT_PROMOTION`
  - 얼굴 노출 방식
    - 얼굴 포함 직접 출연 (`face-cam`)
    - 손/신체 일부만 등장 (`part-shot`)
    - 목소리만 (`voiceover`)
    - 화면 녹화/자료 위주 (`no-face`)
  - 목표 길이
    - 15초 이내
    - 15~30초
    - 30~45초
    - 45~60초
  - 업로드 플랫폼
    - `YOUTUBE`
    - `INSTAGRAM`
    - `TIKTOK`
  - 촬영 / 제작 환경
    - 촬영 여부는 묻지 않는다.
    - 사용 가능한 촬영 환경이나 소스 조건을 한 번에 받는다.
- 하네스는 자유 텍스트보다 선택형 버튼/칩 입력을 우선한다.
- 고정 입력 잠금 블록은 상품 설명 텍스트 블록보다 위에 배치한다.
- 고정 입력 뒤에는 초기 아이디어 seed 블록을 별도로 둔다.
  - 만들고 싶은 이야기 / 아이디어
  - 살리고 싶은 상황, 문제 제기, 반전 포인트
  - 원하는 다음 행동
  - 꼭 넣고 싶은 장면 / 문구
  - 피하고 싶은 방향
- planning에서 다시 묻지 않아도 되는 정보는 intake에서 최대한 잠그고, planning은 슬롯 인터뷰에 집중시킨다.

### `agent-test-chat.html`

- 역할:
  - planning response 조회
  - candidate angle 선택
  - planning message 제출
  - planning refresh options 제출
  - brief 목록/상세/승인/수정 요청 처리
- planning 화면 안에서 brief review 패널을 함께 보여준다.
- `decisionCards`, `clarifyingQuestions`, `planningArtifacts`를 실제 응답에서 렌더링한다.

### `agent-test-guide.html`

- 역할:
  - generation 요청 생성
  - generation 응답 polling
  - guide/script/artifact preview 표시
  - quality surface 표시
  - 개별 artifact fetch
- `GUIDE_JSON`, `SCRIPT_MD`, `SUBTITLE_PLAN_JSON`, `SHOTLIST_JSON`, `VARIANT_BUNDLE_JSON`을 실제 backend에서 읽어온다.
- `generationQualityReview`, `variantBundle`, `guidePreview`, `scriptPreview`를 그대로 표출한다.

## 4. 공통 런타임 설계

### 상태 저장

- `sessionStorage`에는 아래만 저장한다.
  - `projectId`
  - `benchmarkSubmissionId`
  - `benchmarkAnalysisId`
  - `referenceSelectionId`
  - `intakeSubmissionId`
  - `planningSessionId`
  - `briefVersionId`
  - `generationRequestId`
  - 현재 입력값 초안
- 테스트용 fixture 데이터는 저장하지 않는다.
- 페이지 새로고침을 이번 범위에서 주요 검증 대상으로 보지 않더라도, 상태는 가능한 한 복원 가능하게 유지한다.

### API 클라이언트

- 모든 fetch는 same-origin + credential 포함으로 동작시킨다.
- 공통 에러 처리:
  - 401/403: 인증 필요 또는 권한 없음
  - 404: project 또는 artifact 미존재
  - 409/422: backend validation 실패
  - 5xx: Temporal/worker/backend 문제
- JSON 응답과 text/markdown 응답을 모두 처리한다.
- generation과 benchmark analysis처럼 시간이 걸리는 작업은 polling helper를 사용한다.

### 렌더링 원칙

- 페이지별 기존 스타일은 유지한다.
- hardcoded benchmark/planning/generation copy는 모두 backend 응답으로 대체한다.
- 실데이터가 아직 준비되지 않은 경우에는 loading/pending/error state를 명확히 표시한다.
- 각 화면의 CTA는 다음 단계 backend API로 직접 이어져야 한다.

## 5. 구현 순서

### Phase 1. 공통 런타임 전환

- 공통 runtime을 실제 API client 기반으로 유지한다.
- 공통 helper:
  - `apiRequest`
  - `loadSessionState`
  - `saveSessionState`
  - `readProjectContext`
  - `readTimeline`
  - `pollUntilReady`
- 페이지 전환은 클라이언트 내 임시 내비게이션이 아니라 실제 project/session state 기반으로 한다.

### Phase 2. Benchmark / Analysis

- URL 페이지에서 project 생성과 benchmark submit을 실제로 호출한다.
- analysis 페이지에서는 benchmark analysis만 보여준다.
- reference dimension은 planning 인터뷰에서 자연어 선택지로 수집한다.
- category 선택은 intake 페이지의 기획 설정 단계에서 진행한다.
- intake 제출은 별도 intake 페이지에서 backend validation에 맞춘다.
- intake form은 선택형 고정 입력 contract를 기준으로 렌더링한다.
- analysis 요약을 intake 상단에 다시 보여주고, 사용자는 그 근거를 본 뒤 제약조건을 입력해야 한다.

### Phase 3. Planning / Brief

- planning response의 `candidateAngles`, `decisionCards`, `clarifyingQuestions`, `planningArtifacts`를 렌더링한다.
- planning message 제출과 refresh options를 backend에 보낸다.
- brief list/detail/approve/revise를 planning 화면에서 함께 다룬다.
- planning revision은 project status와 currentStep 변화를 화면에서 즉시 보여준다.
- planning 질문은 아래 순서를 기본값으로 삼는다.
  1. `hook_point`
  2. `story_direction`
  3. `core_message`
  4. `target_reaction`
  5. `cta_goal`
- 질문은 분석 근거를 먼저 보여주고, 제안형 선택지를 우선 렌더링한 뒤 `직접 입력`을 마지막 옵션으로 둔다.
- 사용자의 답이 비어 있거나 추상적이면 조건부 꼬리질문을 만들되, 같은 슬롯은 최대 2회까지만 보완 질문을 허용한다.
- CTA가 intake에서 이미 충분히 고정된 경우 planning에서는 `이 방향 그대로 갈까요?` 수준의 재확인만 허용한다.
- 카테고리별 질문 우선순위는 아래처럼 다르게 해석한다.
  - 자기서사형 / 브이로그형: 후킹, 스토리 방향, 성취/반전 포인트, 원하는 반응
  - 상품 홍보형 / 리뷰형: 강조할 장점, 사용자 경험/후기 포인트, 신뢰 vs 구매욕구, CTA
  - 정보 전달형 / 튜토리얼형: 핵심 메시지, 전개 방식, 정보성 반응, 저장/공유/팔로우 CTA

### Phase 4. Generation / Artifacts

- approved brief 기준으로 generation request를 생성한다.
- generation 응답을 polling하고, completed 시 guide/script/artifact preview를 그린다.
- artifact fetch 버튼으로 `GUIDE_JSON`, `SCRIPT_MD`, `VARIANT_BUNDLE_JSON`, `SHOTLIST_JSON`, `SUBTITLE_PLAN_JSON`을 확인한다.
- quality surface는 `planningSurface`, `generationQualityReview`, `variantBundle`, `productionSurface`, `output_audit_report` 중심으로 구성한다.

### Phase 5. Project Hub / Timeline

- `agent-test.html`에 project hub를 둔다.
- `GET /api/v1/projects/{projectId}`와 `/timeline`을 보여준다.
- 현재 단계가 어디인지, 어떤 signal이 마지막으로 들어갔는지 한눈에 보이게 한다.

## 6. 검증 시나리오

### 시나리오 A. 새 project 시작

1. project 생성
2. benchmark 제출
3. benchmark analysis 완료 확인
4. intake 화면에서 category와 고정 입력 선택
5. 초기 아이디어 seed 입력
6. intake 제출
7. planning 화면 진입
8. brief 승인
9. generation 요청
10. guide/script/artifact 확인

### 시나리오 B. brief revision loop

1. planning 결과 확인
2. brief 상세 확인
3. revise 요청 제출
4. planning 상태로 회귀했는지 확인
5. planning message로 재조정
6. 다시 brief 승인
7. generation 재실행

### 시나리오 D. 분석 근거 기반 인터뷰

1. analysis 화면에서 hook / 구조 / 자막 / 편집 리듬 요약 확인
2. intake 화면에서 category, 얼굴 노출 방식, 길이, 플랫폼, 촬영 / 제작 환경을 고정
3. planning 첫 질문이 분석 근거를 인용한 `hook_point` 또는 category 우선 슬롯인지 확인
4. 선택지형 응답이 draft에 반영되는지 확인
5. 답변이 모호할 때 같은 슬롯에 대한 보완 질문이 최대 2회까지만 생성되는지 확인
6. 필수 슬롯이 채워지면 planning이 승인 가능 상태로 이동하는지 확인

### 시나리오 C. production artifact 확인

1. generation 완료
2. `GUIDE_JSON` 확인
3. `SCRIPT_MD` 확인
4. `VARIANT_BUNDLE_JSON` 확인
5. `SHOTLIST_JSON` 또는 `SUBTITLE_PLAN_JSON` 확인
6. `generationQualityReview`와 `variantBundle`의 일치성 확인

## 7. 완료 기준

- 페이지에서 보이는 데이터가 하드코딩된 profile이 아니라 backend DTO여야 한다.
- `projectId`를 기준으로 모든 페이지가 같은 흐름을 공유해야 한다.
- benchmark / planning / brief / generation의 각 단계가 backend validation을 통과해야 한다.
- Temporal은 Spring API를 통해 간접 검증되고, UI는 실제 workflow 결과를 읽어야 한다.
- `planningArtifacts`, `generationQualityReview`, `variantBundle`, `output_audit_report`, `production_surface`가 실제 응답 기반으로 렌더링되어야 한다.
- intake는 분석 결과를 다시 보여준 뒤 선택형 고정 입력을 받는 구조여야 한다.
- planning은 분석 근거 기반 질문, 선택지 우선, 조건부 꼬리질문, 종료 조건을 하네스에서 검증 가능해야 한다.

## 8. 남은 비고

- 현재 backend는 `PRODUCT_PROMOTION` intake만 정식 지원한다.
- 이 테스트 페이지도 우선은 `PRODUCT_PROMOTION` 기준으로 완성한다.
- 나중에 category가 늘어나면 intake form과 planning view를 category-aware로 확장한다.
- `agent-test`는 완성 이후에도 feature gate가 아니라 QA surface로 유지한다.
