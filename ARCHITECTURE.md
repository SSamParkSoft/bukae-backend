# Architecture

이 문서는 상세 설계서가 아니라 architecture 문서 진입점이다.
최신 기준 문서 목록은 `docs/index.md`를 따른다.

## 핵심 기준 문서

- 전체 문서 지도: `docs/index.md`
- 시스템 개요: `docs/architecture/system-overview.md`
- workflow lifecycle: `docs/architecture/workflow-lifecycle.md`
- backend 구조: `docs/architecture/project-backend-structure.md`
- backend-AI 계약: `docs/architecture/ai-backend-contracts.md`
- 네이밍 기준: `docs/architecture/naming-conventions.md`
- 하네스 런타임: `docs/architecture/agent-test-runtime.md`

## 개요

`bukae-backend`는 project API, Temporal gateway, persistence worker, projection, agent-test QA UI를 제공하는 Spring 저장소다.

## 핵심 경계

- 사용자와 브라우저는 backend API와 정적 페이지를 통해 상호작용한다.
- backend는 Temporal workflow start / signal을 보낸다.
- Python worker가 실행한 결과를 persistence activity로 저장하고 projection을 갱신한다.

## 런타임 경로

1. project API가 요청을 받는다.
2. service가 상태와 write model을 갱신한다.
3. gateway가 Temporal workflow를 시작하거나 signal을 보낸다.
4. AI worker 결과를 persistence activity로 받아 저장한다.
5. API / projection / agent-test UI가 최신 surface를 읽는다.
