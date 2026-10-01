# System Overview

## 목적

`bukae-backend`는 영상 레퍼런스 분석과 신규 기획의 API, 상태 저장, projection, 이력 조회를 제공한다.

## 현재 실행 흐름

1. `POST /api/v1/reference-analyses`가 영상 분석을 생성한다.
2. `POST /api/v1/reference-ideations`가 완료된 레퍼런스를 선택해 신규 기획을 생성한다.
3. Backend reference lifecycle workflow가 AI activity를 실행하고 reference persistence activity로 결과를 저장한다.
4. 사용자는 backend 결과·이력·PDF surface로 저장 결과를 읽는다.

## 구형 Project 실행 경계

- 구형 project 생성, template preparation, generation 생성은 HTTP 410 `PROJECT_EXECUTION_RETIRED`로 종료됐다.
- 구형 start/signal 및 성공 callback은 차단한다. Project persistence activity interface·구현·worker 등록과 실행전용 queue 설정을 제거했다.
- 저장된 project/benchmark/planning/generation 결과와 history/PDF/ownership 검증은 유지한다.
- 프로젝트 취소, outbox terminal cleanup, 기존 `PlanAccessService.fail`을 사용하는 정리를 유지한다. 정책은 `workflow-lifecycle.md`를 따른다.

## 운영 토폴로지

- `api-server`는 reference analysis와 ideation workflow/persistence worker를 담당한다.
- `bukae-ai` worker는 현재 reference analysis와 ideation AI activity를 실행한다.
- Worker startup/diagnostics는 reference lifecycle/persistence queue를 표시한다.

## 핵심 파일

- `api-server/src/main/java/com/java/bukae/project/controller/ReferenceIntelligenceController.java`
- `api-server/src/main/java/com/java/bukae/project/controller/ReferenceIdeationController.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/TemporalWorkflowConfig.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/reference/ReferenceAnalysisPipelineWorkflowImpl.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/common/CommonReferenceAnalysisWorkflowImpl.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxService.java`
