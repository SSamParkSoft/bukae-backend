# UI Smoke Scope

## 목적

- `tests/ui`는 제품 전체 frontend를 검증하는 E2E 테스트 세트가 아니다.
- 현재 범위는 `agent-test` 하네스 정적 화면의 smoke 검증이다.

## 현재 포함 범위

- 시작 허브
- 벤치마크 URL 입력
- 분석 대기 / 분석 결과
- 기획 프리세팅
- 가이드 화면

## 현재 제외 범위

- 실제 브라우저-백엔드 인증 연동
- 실서버 API 호출
- 제품 전용 frontend module E2E
- 모바일 / 태블릿 레이아웃
- 성능 계측, 시각 회귀 스냅샷, 접근성 전체 감사

## 실행 방식

- Playwright는 `tests/ui/static-server.mjs`로 `api-server/src/main/resources/static`를 정적 서빙한다.
- 루트 `/`는 `index.html`을 통해 hub 화면을 렌더링한다.
- smoke 테스트는 하네스 정적 자산을 직접 열고, `sessionStorage` 상태 주입으로 화면 분기를 검증한다.
- 따라서 이 테스트는 runtime contract 회귀를 빠르게 잡는 용도이지, backend integration test 대체물이 아니다.

## 운영 원칙

- `tests/ui`의 기본 책임은 하네스 화면 구조와 핵심 상태 surface가 깨지지 않았는지 확인하는 것이다.
- 새 제품 frontend가 별도 module로 분리되면, 그쪽 E2E는 `tests/ui`와 분리된 테스트 세트로 운영한다.
- 하네스 smoke가 통과해도 backend API, workflow, projection contract가 올바르다는 뜻은 아니므로 별도 계약/통합 테스트가 필요하다.

## 현재 canonical 파일

- `tests/ui/agent-test-ui-smoke.spec.mjs`
- `tests/ui/static-server.mjs`
- `playwright.config.mjs`
- `package.json`의 `ui:smoke`
