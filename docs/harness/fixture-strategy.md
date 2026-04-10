# Fixture Strategy

## 문서 목적

- backend 하네스가 어떤 fixture와 mock context로 API/DTO를 검증할지 정리한다.

## fixture 분류

- benchmark fixture
- category별 intake fixture
- planning clarifying branch fixture
- brief revision fixture
- generation retry fixture
- generation feedback re-entry fixture

## 최소 검증 세트

1. benchmark happy path
2. intake validation error
3. planning refresh as message
4. brief revise -> planning 복귀
5. generation success
6. generation retryable failure

## fixture 설계 원칙

- 한 fixture는 한 상태 전이 문제를 대표하게 만든다.
- DTO assertion 대상 필드는 fixture 문서에 같이 적는다.
- UI fixture와 API fixture를 분리하지 않고 동일 scenario id로 묶는다.
