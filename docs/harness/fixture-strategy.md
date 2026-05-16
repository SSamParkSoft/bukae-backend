# Fixture Strategy

## 문서 목적

- backend 하네스가 어떤 fixture와 mock context로 API/DTO를 검증할지 정리한다.

## fixture 분류

- benchmark fixture
  - normalized analysis section fixture
  - missing thumbnail fallback fixture
- category별 intake fixture
  - category alias fixture
  - custom category fixture
  - core material / planning seed fixture
- planning clarifying branch fixture
  - PT1 slot answer fixture
  - category-specific option fixture
- brief revision fixture
- generation fixture
  - `guidePreview.scenes[]` fixture
  - retryable failure fixture
- generation feedback re-entry fixture

## 최소 검증 세트

1. benchmark happy path
2. benchmark normalized `thumbnail` / `hook` / `structure`
3. intake validation error
4. category alias and custom category
5. planning PT1 slot answer
6. planning refresh as message
7. brief revise -> planning 복귀
8. generation success with `guidePreview.scenes[]`
9. generation retryable failure

## fixture 설계 원칙

- 한 fixture는 한 상태 전이 문제를 대표하게 만든다.
- DTO assertion 대상 필드는 fixture 문서에 같이 적는다.
- UI fixture와 API fixture를 분리하지 않고 동일 scenario id로 묶는다.
- fixture는 frontend memo JSON을 그대로 고정하지 않는다.
- fixture는 backend canonical endpoint와 DTO surface를 기준으로 작성한다.
- raw payload fixture는 normalized response mapper fallback 검증에만 사용한다.
