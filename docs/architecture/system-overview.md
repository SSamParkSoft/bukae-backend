# System Overview

## 목적

`bukae-backend`는 크리에이터용 인터뷰형 숏폼 기획 서비스의 API, 상태 저장, projection, QA UI를 제공한다. 사용자 관점의 6단계 경험을 workflow start / signal / projection 갱신으로 연결하는 제어 평면이다.

## 사용자 기준 6단계

1. URL 입력 및 멀티모달 분석
2. 고정 입력 수집
3. 대화형 기획 보조
4. 조건부 꼬리질문
5. 기획안 생성
6. 산출물 생성 및 검수

## backend가 맡는 일

- project 생성과 상태 초기화
- benchmark, reference, category, intake 입력 수신
- planning 메시지와 refresh 요청 전달
- brief 조회, 승인, revision 요청
- generation 요청, 조회, artifact preview 제공
- `project-persistence` worker로 projection 갱신

## 운영 토폴로지

- AWS `api-server`가 workflow start / signal과 persistence activity worker를 담당한다.
- GPU 서버의 `bukae-ai` worker가 benchmark / planning / generation activity를 실행한다.
- 사용자는 workflow history가 아니라 backend projection/API를 통해 상태를 본다.

## 핵심 파일

- `api-server/src/main/java/com/java/bukae/project/controller/ProjectBenchmarkController.java`
- `api-server/src/main/java/com/java/bukae/project/controller/ProjectIntakeController.java`
- `api-server/src/main/java/com/java/bukae/project/controller/ProjectPlanningController.java`
- `api-server/src/main/java/com/java/bukae/project/service/ProjectPlanningService.java`
- `api-server/src/main/java/com/java/bukae/project/service/ProjectGenerationService.java`
- `api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/TemporalWorkflowConfig.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectTemporalActivitiesImpl.java`
- `api-server/src/main/resources/static/agent-test-runtime.js`
