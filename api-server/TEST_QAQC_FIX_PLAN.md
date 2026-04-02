# API Server 테스트/QAQC 보완 계획

## 1. 기준

- 기준일: `2026-04-02`
- 현재 자동 검사 결과:
  - `./gradlew test`
  - 결과: `145/145` 통과

테스트는 전체적으로 잘 돌아간다. 다만 "테스트가 실제로 얼마나 믿을 만한가" 기준으로 보면, 격리성과 계약 검증 면에서 아쉬운 부분이 분명하다.

## 2. 지금 테스트가 아쉬운 이유

### 2.1 일부 테스트가 외부 초기화에 너무 많이 끌려간다

현재 `@SpringBootTest` 계열 테스트는 전체 컨텍스트를 올리면서 부수효과가 같이 돈다.

대표 사례:

1. `AliCategoryService`의 `@PostConstruct`가 비어 있는 DB를 보면 외부 동기화를 시도한다.
2. 테스트 중 실제 Rabbit listener가 기동되며 `localhost:5672` 연결을 시도한다.

즉, 테스트는 통과했지만 아래 문제가 있다.

1. hermetic test가 아니다.
2. CI/로컬 환경 차이에 민감해질 수 있다.
3. 로그 노이즈가 크다.

### 2.2 테스트 프로필이 RabbitMQ를 사실상 실제 브로커처럼 바라본다

`src/test/resources/application-test.properties`는 현재:

1. `spring.rabbitmq.host=localhost`
2. `spring.rabbitmq.port=5672`

로 되어 있다.

이 상태에서 listener가 살아 있으면, 브로커가 없을 때도 connection refused 로그가 반복된다.

### 2.3 일부 API 계약 테스트가 잘못된 계약을 고정하고 있다

대표 사례:

- `VideoControllerTest`에서 존재하지 않는 비디오 조회가 `500`으로 기대된다.

하지만 실제 도메인 에러 코드는 `VIDEO_NOT_FOUND`이고 의미상 `404`가 맞다. 지금 구조는 테스트가 잘못된 동작을 승인할 수 있다는 뜻이다.

### 2.4 품질 게이트가 테스트에 편중돼 있다

현재 `build.gradle` 기준으로는:

1. JUnit 테스트는 잘 있다.
2. 하지만 `jacoco`, `checkstyle`, `spotbugs`, `pmd` 같은 게이트는 없다.

즉, 테스트는 통과해도 스타일/복잡도/잠재 버그를 자동 차단하는 장치가 약하다.

### 2.5 `project` 런타임은 Temporal-only인데 비활성화 fallback이 너무 조용했다

현재 `project` API와 `agent-test`는 Temporal workflow를 전제로 동작한다.

이 상태에서 `NoopTemporalWorkflowGateway`가 start/signal을 조용히 건너뛰면, 운영 설정 누락이 늦게 드러난다.

따라서 이 경로는 호환 fallback이 아니라 fail-fast 대상으로 다뤄야 한다.

## 3. 우선순위 높은 수정 작업

### P1. 테스트에서 외부 API 동기화가 일어나지 않게 막기

대상:

1. `AliCategoryService` 초기화
2. 외부 API client 초기 부팅 로직

권장 방향:

1. `@PostConstruct` 초기화에 profile/property gate 추가
2. 테스트 프로필에서는 sync를 꺼두기
3. 필요한 테스트만 명시적으로 mock bean 주입

완료 기준:

1. `./gradlew test` 중 외부 HTTP 호출 로그가 사라진다.
2. 테스트가 네트워크 없이 완전히 재현 가능하다.

### P1. 테스트 프로필에서 Rabbit listener/autostart 끄기

대상:

1. status listener
2. DLQ listener
3. listener container auto startup

권장 방향:

1. test profile에서 listener 자동 시작 비활성화
2. listener bean 자체를 테스트에서 제외하거나 mock 처리
3. 메시징 통합 테스트는 별도 슬라이스로 분리

완료 기준:

1. `localhost:5672` connection refused 로그가 테스트에서 사라진다.
2. 메시징 테스트는 필요한 클래스에서만 명시적으로 돈다.

### P1. 잘못된 HTTP 계약 테스트 수정

우선 수정 대상:

1. `VideoControllerTest`의 not-found 시나리오

권장 방향:


1. `IllegalArgumentException` 대신 `BusinessException(VIDEO_NOT_FOUND)`로 테스트
2. 기대 status를 `404`로 수정
3. 에러 payload code/message도 함께 검증

완료 기준:

1. 테스트가 도메인 에러 계약과 일치한다.
2. controller/service/exception handler의 연결이 맞게 고정된다.

### P2. `@SpringBootTest` 범위 줄이기

권장 방향:

1. 전체 컨텍스트 테스트는 꼭 필요한 것만 유지
2. 나머지는 `@WebMvcTest`, `@DataJpaTest`, service unit test로 분리
3. mock 범위를 명확하게 줄이기

완료 기준:

1. 테스트 속도와 격리성이 동시에 좋아진다.
2. 실패 원인 파악이 더 쉬워진다.

### P2. 테스트 프로필 노이즈 줄이기

권장 방향:

1. `springdoc` 비활성화
2. 불필요한 startup batch 비활성화
3. 테스트 로깅 레벨 조정

완료 기준:

1. 실패 시 중요한 로그만 눈에 들어온다.

### P2. 커버리지/정적 분석 게이트 추가

권장 도구:

1. `jacoco`
2. `checkstyle`
3. `spotbugs`
4. 필요 시 `pmd`

권장 기준:

1. controller/service/core package coverage 하한선 도입
2. PR에서 lint/bug-pattern 검출 자동화

## 4. 추천 실행 순서

1. test profile에서 외부 sync와 listener autostart 끄기
2. 잘못된 500 계약 테스트를 404 계약으로 수정
3. `@SpringBootTest` 범위를 줄여 슬라이스 테스트로 재배치
4. startup 노이즈 제거
5. `jacoco` + 정적 분석 게이트 추가

## 5. 완료 판단 기준

아래가 되면 테스트 품질이 확실히 올라간다.

1. 테스트가 네트워크/RabbitMQ 없이도 안정적으로 돈다.
2. API 에러 계약이 테스트에 정확히 반영된다.
3. 테스트 로그가 조용하고 읽기 쉽다.
4. 커버리지와 정적 분석이 CI에서 자동으로 체크된다.

## 6. 한 문장 요약

`api-server`는 테스트 개수와 범위는 좋지만, 아직 "격리된 테스트"라기보다 "운 좋게 통과하는 통합 테스트" 성격이 일부 남아 있다. 먼저 외부 초기화와 메시징 자동 기동을 테스트에서 끄고, 잘못된 HTTP 계약 테스트부터 바로잡는 것이 우선이다.
