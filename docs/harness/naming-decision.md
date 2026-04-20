# Harness Naming Decision

## 결정

- `agent-test-*` 네이밍은 제품 UI 이름으로 승격하지 않는다.
- 현재 단계에서는 `agent-test`를 QA 하네스 / runtime verification surface의 공식 이름으로 유지한다.

## 근거

- 현재 정적 페이지와 런타임 파일은 실제 제품 화면이라기보다 `project` lifecycle을 점검하는 검증 surface다.
- 문서 전반에서도 `agent-test`는 benchmark -> analysis -> intake -> planning -> generation 흐름을 재현하는 하네스로 정의돼 있다.
- 라우트와 파일명이 모두 `agent-test-*`에 강하게 결합돼 있고, 테스트도 이 surface를 기준으로 작성돼 있다.
- 지금 시점에 제품 이름처럼 바꾸면 실제 얻는 이득보다 라우팅/문서/테스트 rename 비용이 더 크다.

## 적용 원칙

- 제품 사용자에게 노출되는 개념명은 `시작`, `벤치마크`, `분석`, `기획 설정`, `기획`, `생성` 같은 제품 용어를 사용한다.
- 내부 파일명, 테스트명, 하네스 문서, QA 시나리오에서는 `agent-test`를 유지한다.
- `agent-test`는 backend API와 workflow 상태를 검증하는 하네스 용어이지, 최종 제품 브랜딩 용어가 아니다.

## 후속 영향

- 체크리스트 4번의 `제품 UI로 쓸 경우 agent-test 대신 제품성 있는 이름으로 변경한다`는 현재 결정 기준에서는 즉시 수행 대상이 아니다.
- 대신 `/` 진입 구조 정리, 하네스 문서 분리, 제품용 frontend surface 분리 작업을 후속으로 진행한다.
- 추후 실제 제품 전용 frontend module이 생기면 그때 제품 라우트/파일명을 별도로 정의한다.
