# Naming Conventions

## 목적

- 제품 용어와 내부 QA 용어를 섞지 않기 위한 기준을 고정한다.
- 구조 개선 체크리스트의 네이밍 항목을 위한 기준 문서로 사용한다.

## 용어 정의

### `agent-test`

- 의미: backend workflow와 정적 UI를 점검하는 QA harness 이름
- 사용 허용 범위:
  - static harness 파일명
  - harness 문서
  - UI smoke 테스트
- 사용 금지 범위:
  - 제품 화면 라벨
  - public API 필드명
  - 제품 문서의 사용자 노출 명칭

### `harness`

- 의미: 제품 플로우를 검증하기 위한 내부 테스트 환경, 시나리오, smoke/journey 도구 모음
- 포함 예:
  - fixture 전략
  - UI smoke
  - scenario matrix

### `evaluation`

- 의미: planning / generation / benchmark 결과를 점수나 rubric으로 평가하는 품질 체계
- 구분:
  - 제품 런타임 evaluation: 품질 gate, trace, score summary
  - QA evaluation: fixture set, 회귀 검증 기준

### `runtime`

- 의미: workflow step 실행 시 실제 orchestration에 참여하는 실행 계층
- 허용 예:
  - `benchmark_runtime`
  - `generation_runtime`
  - `project runtime`
- 주의:
  - 파일명이 지나치게 넓으면 구체 역할을 더 드러내는 이름으로 바꾸는 것을 우선 검토한다.

## 제품 노출 이름 vs 내부 QA 용어

### 제품에 노출되는 이름

- 프로젝트
- 레퍼런스 영상 분석
- 기획 프리세팅
- AI 기획 pt1 / pt2
- 브리프
- 촬영 가이드

### 내부 QA 용어

- agent-test
- harness
- fixture
- smoke
- journey
- evaluation fixture set

원칙:

- controller route, public DTO, frontend surface 텍스트에는 내부 QA 용어를 넣지 않는다.
- QA 용어는 `docs/harness`, `tests`, `static/agent-test*` 같은 내부 자산에만 남긴다.

## Java 패키지명

- 현재: `com.java.bukae`
- 상태: MVP 이후 변경 대상
- 목표 후보:
  - `com.bukae`
  - `com.bukae.api`

주의:

- 지금 단계에서 일괄 rename은 import churn과 migration cost가 커서 보류한다.
- 신규 문서에서는 현 패키지명을 “임시 역사적 이름”으로 취급한다.

## 실험성 / 과거 용어 스캔 결과

### 유지 허용

- `agent-test-*`
  - 하네스 전용 파일이므로 유지
- `evaluation_*`
  - 품질/회귀 의미가 명확하면 유지
- `*runtime*`
  - 실제 runtime orchestration 의미가 맞으면 유지

### 후속 정리 후보

- `worker/scripts/prototype_spin.py`
  - `prototype` 용어가 남아 있어 목적이 불명확하다.
  - 사용 중이면 역할 기반 이름으로 변경하고, 미사용이면 archive 또는 삭제 후보로 본다.

### 변경하지 않을 항목

- 기존 Flyway migration 파일명
  - 히스토리 보존이 우선이므로 과거 명칭을 유지한다.
  - 이후 migration부터 현재 제품 도메인 용어만 사용한다.
