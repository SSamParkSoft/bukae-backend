# Scenario Matrix

## 문서 목적

- backend 하네스가 어떤 시나리오를 자동화하고 어떤 시나리오는 수동 QA로 남기는지 정리한다.

## 단계별 시나리오

- benchmark
  - happy
  - download failure
  - degraded analysis
- fixed inputs
  - happy
  - validation error
- planning
  - happy
  - clarifying question branch
  - refresh branch
  - retryable failure
- brief
  - approve
  - revise
- generation
  - success
  - retryable failure
  - artifact fetch
  - re-entry after revision

## 자동화 우선순위

1. benchmark happy
2. intake happy
3. planning refresh branch
4. brief revise branch
5. generation failure branch
6. generation feedback -> planning revision branch

## 현재 공백

- fallback mode가 benchmark DTO top-level contract로 노출되지 않는다.
- category별 planning 차이를 assertion하는 시나리오가 부족하다.
