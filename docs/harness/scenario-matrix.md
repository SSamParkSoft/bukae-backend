# Scenario Matrix

## 문서 목적

- backend 하네스가 어떤 시나리오를 자동화하고 어떤 시나리오는 수동 QA로 남기는지 정리한다.

## 단계별 시나리오

- benchmark
  - happy
  - download failure
  - degraded analysis
  - normalized thumbnail / hook / structure section fallback
- fixed inputs
  - happy
  - validation error
  - category alias / custom category
  - planning seed with core material
- planning
  - happy
  - clarifying question branch
  - refresh branch
  - retryable failure
  - PT1 slot answer branch
  - category-specific option branch
- brief
  - approve
  - revise
- generation
  - success
  - retryable failure
  - artifact fetch
  - `guidePreview.scenes[]` render
  - re-entry after revision

## 자동화 우선순위

1. benchmark happy
2. benchmark normalized analysis sections
3. intake happy
4. category alias / custom category
5. planning PT1 slot branch
6. planning refresh branch
7. brief revise branch
8. generation `guidePreview.scenes[]`
9. generation failure branch
10. generation feedback -> planning revision branch

## 현재 공백

- fallback mode가 benchmark DTO top-level contract로 노출되지 않는다.
- category별 planning 차이를 assertion하는 시나리오가 부족하다.
- frontend memo field와 backend DTO surface의 mapping assertion이 없다.
- generation scene card는 현재 계약상 raw `guidePreview.scenes[]` shape를 사용한다. top-level typed scene DTO가 필요해지면 별도 API migration으로 다룬다.
