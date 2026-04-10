# Harness Engineering Reference

## 적용 기준

이 저장소는 OpenAI의 하네스 엔지니어링 글에서 제안한 세 가지 원칙을 따른다.

1. `AGENTS.md`는 짧은 입구 문서여야 한다.
2. 아키텍처, 제품 흐름, 품질 기준은 `docs/`가 시스템 오브 레코드가 된다.
3. agent-test와 project runtime 하네스는 문서와 체크 스크립트로 같이 관리한다.

## 우리 저장소에의 적용

- `AGENTS.md -> ARCHITECTURE.md -> docs/index.md`를 기본 진입 경로로 쓴다.
- project API / DTO / agent-test 흐름은 `docs/architecture`와 `docs/product`에 기록한다.
- loading / failure / retry UX는 `docs/product/failure-surfaces.md`와 실제 구현이 같이 움직여야 한다.
- agent-test 시나리오는 `docs/generated/agent-test-scenarios.yaml`에 남긴다.
- 하네스 운영 문서는 `docs/harness/` 아래에 두고, runtime contract / fixture / observability / revision loop를 분리한다.

## 외부 참고

- OpenAI, “Harness engineering: leveraging Codex in an agent-first world”
- OpenAI Agents SDK, “Guardrails”
- OpenAI Agents SDK, “Tracing”
