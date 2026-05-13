# Auth Resource Server Hardening

Status: completed
Started at: 2026-05-12
Completed at: 2026-05-13
Owner: backend

## 완료 요약

- API 보호 계층을 Spring Security Resource Server `oauth2ResourceServer().jwt()` 기반으로 전환했다.
- 기존 `JwtAuthenticationFilter`와 테스트 fixture의 레거시 필터 import를 제거해 access token 검증 경로를 Resource Server로 단일화했다.
- `JwtTokenProvider`는 access token 발급 전용 컴포넌트로 축소했다.
- JWT 발급 claim에 `iss`, `aud`, `nbf`, `jti`, 배열형 `roles`를 추가하고, 검증 단계에서 issuer/audience/timestamp를 확인한다.
- Refresh token은 opaque random token으로 전환하고 DB에는 HMAC hash만 저장한다.
- Refresh token rotation, family reuse detection, revoke-all, cleanup path를 구현했다.
- `/api/v1/auth/refresh`는 HttpOnly cookie 기반 계약을 유지하되 Origin/Referer allow-list 검증을 추가했다.
- OAuth2 authorization request cookie의 Java native deserialization을 제거하고 signed JSON DTO codec으로 교체했다.
- OAuth2 legacy access-token query 옵션에서 access token 생성 실패 시 refresh session/cookie가 발급되지 않도록 순서를 보강했다.
- 운영 schema ownership은 Flyway로 정리하고, Hibernate는 `validate`로 변경했다. 테스트 프로필은 `create-drop`을 유지한다.
- 프론트 API 계약은 유지했다. Refresh 응답 body에는 refresh token을 노출하지 않고, refresh token은 `Set-Cookie`로만 전달한다.

검증:

- `cd api-server && ./gradlew test`
- `python3 scripts/check_agent_docs.py`

## 목적

추가 인프라 없이 현재 Spring API 서버 안에서 인증/인가 구조를 Spring Security 표준에 더 가깝게 정리한다.

현재 목표는 Keycloak, Auth0, 별도 Spring Authorization Server 같은 외부 인증 인프라를 도입하는 것이 아니다. 대신 단일 Spring 서버 내부에서 토큰 발급 책임과 API 보호 책임을 분리하고, API 보호 계층은 Spring Security OAuth2 Resource Server 흐름을 사용하도록 전환한다.

최종 설명 가능한 아키텍처는 다음과 같다.

```text
Spring API Server
├─ Auth Issuer Module
│  ├─ OAuth2 Login 성공 처리
│  ├─ Access JWT 발급
│  ├─ Refresh Token 발급/회전
│  └─ Refresh Session DB 관리
│
├─ Resource Server Module
│  ├─ oauth2ResourceServer().jwt()
│  ├─ JwtDecoder
│  ├─ issuer/audience/exp/nbf 검증
│  └─ JwtAuthenticationConverter로 roles 매핑
│
└─ Protected API
   └─ Authorization: Bearer access_token
```

면접/포트폴리오 관점의 핵심 설명은 다음이다.

> 별도 인증 서버를 운영할 정도의 규모는 아니어서 토큰 발급 책임은 단일 Spring API 서버 내부 모듈로 유지했다. 대신 API 보호 계층은 Spring Security OAuth2 Resource Server 표준 흐름으로 구성해 JWT 검증, claim validation, authority mapping을 프레임워크 표준에 맞췄다. Refresh token은 HttpOnly cookie와 DB hash 저장, rotation, reuse detection으로 관리해 stateless access token과 stateful refresh session의 장점을 조합했다.

## 현재 상태

이 섹션은 구현 착수 당시의 baseline 기록이다. 최종 상태는 위의 완료 요약과 아래 구현 파일 매핑을 기준으로 본다.

### 코드 기준

- `api-server/src/main/java/com/java/bukae/config/SecurityConfig.java`
  - `SecurityFilterChain`에서 `csrf`를 비활성화한다.
  - `JwtAuthenticationFilter`를 `UsernamePasswordAuthenticationFilter` 앞에 직접 등록한다.
  - `/api/v1/auth/refresh`는 `permitAll`이다.
  - CORS는 `allowedOrigins`, credentials 허용, `Authorization`/`Set-Cookie` 노출로 구성되어 있다.
- `api-server/src/main/java/com/java/bukae/security/jwt/JwtAuthenticationFilter.java`
  - `Authorization: Bearer` 헤더에서 access token을 읽는다.
  - SSE 호환을 위해 `?token=` query parameter도 허용한다.
  - `/api/v1/auth/refresh`는 access token 검증을 건너뛴다.
  - 검증 성공 시 직접 `SecurityContextHolder`에 `Authentication`을 넣는다.
- `api-server/src/main/java/com/java/bukae/security/jwt/JwtTokenProvider.java`
  - `jjwt`와 HMAC secret 기반으로 access/refresh JWT를 발급하고 검증한다.
  - access token에는 `sub`, `iat`, `exp`, `roles`, `email`이 들어간다.
  - refresh token도 JWT로 발급된다.
- `api-server/src/main/java/com/java/bukae/user/service/auth/AuthService.java`
  - refresh token JWT 자체 검증 후 DB의 `tokenValue`와 raw string 비교를 수행한다.
  - refresh 시 기존 row의 token 값을 새 token으로 교체한다.
- `api-server/src/main/java/com/java/bukae/user/entity/auth/RefreshToken.java`
  - `tokenValue`에 refresh token 원문이 저장된다.
  - `userId`, `expiryDate`만 있어 refresh token family, reuse detection, revoked 상태를 표현하기 어렵다.
- `api-server/src/main/java/com/java/bukae/security/util/CookieUtils.java`
  - refresh cookie는 HttpOnly/SameSite/Secure 정책을 지원한다.
  - OAuth2 authorization request cookie는 Java native serialization/deserialization을 사용한다.
- `api-server/src/main/java/com/java/bukae/security/handler/OAuth2AuthenticationSuccessHandler.java`
  - OAuth2 로그인 성공 시 refresh token을 발급하고 DB 저장 후 cookie로 내려준다.
  - `app.oauth2.access-token-query-enabled`가 켜진 경우 access token을 redirect query parameter로 붙일 수 있다.

### 장점

- Stateless access token과 DB 기반 refresh token을 함께 사용한다.
- Refresh Token Rotation 의도가 이미 코드에 반영되어 있다.
- refresh token은 HttpOnly cookie로 전달되어 JS 접근을 막는다.
- CORS allow-list와 credentials 설정이 분리되어 있다.
- OAuth redirect URI validator가 있어 open redirect 위험을 낮추고 있다.

### 보강할 점

- API 인증이 Spring Security Resource Server 표준 흐름이 아니라 커스텀 필터 중심이다.
- access token claim 검증이 `exp`, signature 중심이고 `iss`, `aud`, `nbf`, `jti` 기준이 없다.
- refresh token 원문이 DB에 저장된다.
- refresh token rotation은 row 교체 방식이라 이전 토큰 재사용 감지와 token family revoke가 어렵다.
- refresh endpoint는 cookie credential을 쓰지만 CSRF/Origin 방어가 명확하지 않다.
- `?token=` fallback은 URL/log/referrer 노출 위험이 있다.
- OAuth authorization request cookie deserialization은 client-provided Java serialized object를 복원하는 패턴이라 장기적으로 제거해야 한다.

## 범위

### 환경 전제

현재 DB는 아직 운영 데이터 보존이 필요한 단계가 아니다. 따라서 이번 계획은 무중단 data migration보다 깨끗한 최종 스키마를 우선한다.

허용되는 선택지:

- 개발/스테이징 DB drop 후 재생성
- `spring.jpa.hibernate.ddl-auto=create` 또는 `create-drop`을 이용한 검증용 재생성
- Flyway 새 migration에서 기존 `refresh_tokens`를 drop/recreate
- 기존 refresh token/session 전량 무효화 후 사용자 재로그인 유도

그래도 repo hygiene을 위해 이미 공유된 과거 Flyway migration 파일을 임의 수정하는 방식은 피한다. 단, 로컬/스테이징 DB를 날리고 새 migration history로 다시 올리는 것은 가능하다.

### 이번 active plan에 포함

- API access token 인증을 Spring Security OAuth2 Resource Server 기반으로 전환한다.
- access token claim을 표준화한다.
- refresh token을 opaque random token으로 바꾸고 DB에는 hash만 저장한다.
- refresh token rotation, reuse detection, family revoke를 도입한다.
- `/api/v1/auth/refresh`에 프론트 변경 없는 Origin/Referer allow-list 방어를 추가한다.
- 기존 프론트 API 계약을 유지한다.
- query parameter access token은 즉시 제거하지 않고 위험 축소 계획을 문서화한다.
- OAuth authorization request cookie deserialization 제거는 별도 후속 단계로 분리하되, 설계 기준을 이 문서에 포함한다.

### 이번 active plan에서 제외

- Keycloak/Auth0/Cognito 등 외부 IdP 도입
- 별도 Spring Authorization Server 프로세스 도입
- 프론트 코드 수정
- 전체 세션 기반 인증 전환
- 모든 API scope 모델 재설계

## 호환성 원칙

프론트 변경 없이 전환하기 위해 다음 계약을 유지한다.

- 로그인 성공 후 프론트가 access token을 얻는 기존 흐름을 유지한다.
- `/api/v1/auth/refresh` endpoint path와 method를 유지한다.
- refresh token은 계속 HttpOnly cookie로 갱신한다.
- refresh 응답은 기존 `TokenResponse` shape를 유지한다.
  - `accessToken`
  - `accessExpiresIn`
  - `tokenType`
- 프론트는 기존처럼 `Authorization: Bearer {accessToken}`을 보낼 수 있어야 한다.
- 프론트는 refresh 요청에 `credentials: 'include'`만 유지하면 된다.
- CSRF 방어 1차 단계는 추가 header를 요구하지 않고 `Origin`/`Referer` allow-list 검증으로 처리한다.

## 목표 설계

### Access token

Access token은 JWT로 유지한다. 발급은 기존 API 서버 내부 `Auth Issuer Module`이 담당한다.

필수 claim:

```json
{
  "iss": "https://api.bukae.app",
  "aud": "bukae-api",
  "sub": "user-uuid",
  "email": "user@example.com",
  "roles": ["ROLE_USER"],
  "iat": 1710000000,
  "nbf": 1710000000,
  "exp": 1710003600,
  "jti": "uuid"
}
```

정책:

- `iss`: 운영 API issuer를 env로 관리한다.
- `aud`: resource server audience를 env로 관리한다.
- `sub`: user UUID를 넣는다.
- `roles`: 배열 형태를 기본으로 한다. 기존 comma string과의 임시 호환은 decoder/converter에서만 처리한다.
- `jti`: access token 추적과 차후 blacklist/token version 확장을 위해 발급한다.
- access token TTL은 현행 값을 유지한다.

### JWT signing

1차 목표는 Resource Server 전환과 refresh token hardening이다. 서명 알고리즘 전환은 별도 판단점으로 둔다.

선택지:

- Phase 1: 기존 HMAC secret 유지
  - 장점: env/배포 변경이 적다.
  - 단점: issuer와 verifier가 같은 secret을 공유한다.
- Phase 2: RSA/EC key pair 전환
  - 장점: 발급 private key와 검증 public key 책임을 분리할 수 있어 설명력이 좋다.
  - 단점: env secret 형식, key rotation, 테스트 fixture 수정이 필요하다.

이번 계획의 기본 경로는 `Phase 1 HMAC 유지 + Spring NimbusJwtDecoder 사용`이다. 단, issuer와 decoder가 같은 JWS 알고리즘을 명시적으로 사용해야 한다. 현재 `jjwt`의 `signWith(key)`는 key 길이에 따라 알고리즘 선택이 달라질 수 있으므로, Resource Server 전환 시에는 access token 발급 알고리즘과 `NimbusJwtDecoder`의 `MacAlgorithm`을 함께 고정한다. RSA/EC 전환은 access token Resource Server 전환 이후 별도 PR로 수행한다.

### API 인증

`JwtAuthenticationFilter`의 access token 검증 책임을 Spring Security Resource Server로 옮긴다.

목표 구성:

```java
http
    .oauth2ResourceServer(oauth2 -> oauth2
        .jwt(jwt -> jwt
            .decoder(jwtDecoder())
            .jwtAuthenticationConverter(jwtAuthenticationConverter())
        )
    );
```

필요 bean:

- `JwtDecoder`
  - HMAC 유지 시 `NimbusJwtDecoder.withSecretKey(...)`
  - issuer validator
  - audience validator
  - timestamp validator with clock skew
- `JwtAuthenticationConverter`
  - `roles` claim을 `ROLE_*` authority로 변환
  - 기존 comma string `roles`와 신규 array `roles`를 이행 기간 동안 모두 지원
  - principal name은 `sub` 기준
- `BearerTokenResolver`
  - 기본은 `Authorization: Bearer` header만 허용
  - `/api/v1/auth/refresh`에서는 header가 있어도 null을 반환하여 expired access token이 refresh flow를 막지 않도록 한다.
  - query parameter token은 기본 비활성화한다.
- optional adapter
  - 기존 controller가 `@AuthenticationPrincipal UserPrincipal`을 기대한다면, `JwtAuthenticationConverter`에서 `UserPrincipal` 기반 `AbstractAuthenticationToken`을 만들거나 controller principal 사용 방식을 정리해야 한다.

### Refresh token

Refresh token은 JWT가 아니라 opaque random token으로 전환한다.

발급:

```text
raw_refresh_token = base64url(secure_random_32_or_64_bytes)
token_hash = SHA-256(raw_refresh_token + server_pepper)
```

저장:

- DB에는 `raw_refresh_token`을 저장하지 않는다.
- cookie에는 raw token만 저장한다.
- 서버는 요청으로 들어온 raw token을 hash하여 DB에서 조회한다.

권장 table shape:

```text
refresh_tokens
- id
- user_id
- token_hash
- family_id
- expires_at
- revoked_at
- rotated_at
- replaced_by_token_id
- created_at
- updated_at
- last_used_at
- user_agent_hash
- ip_hash
```

정책:

- `family_id`: 로그인 세션 단위 식별자.
- 정상 refresh:
  - 현재 token row를 `rotated_at` 처리한다.
  - 새 row를 발급한다.
  - 새 row의 `family_id`는 기존 family를 유지한다.
  - 기존 row의 `replaced_by_token_id`를 새 row로 연결한다.
- 동시성:
  - refresh rotation은 같은 token에 대해 동시에 두 요청이 들어올 수 있으므로 transaction boundary와 row-level lock을 명확히 한다.
  - 첫 요청만 성공하고 후속 요청은 reuse detection으로 family revoke될 수 있다. 이 정책이 너무 공격적이면 짧은 grace window 또는 idempotency key를 별도 설계한다.
- 재사용 감지:
  - 이미 `rotated_at` 또는 `revoked_at`인 token_hash가 다시 들어오면 token reuse로 판단한다.
  - 해당 `family_id`의 모든 refresh token을 revoke한다.
  - 응답은 기존과 동일하게 `A002 INVALID_REFRESH_TOKEN` 또는 보안 이벤트용 별도 code로 정리한다.
- logout:
  - user 단위 전체 삭제보다 현재 cookie token의 family revoke를 우선한다.
  - 단, 기존 API 계약상 `logout(userId)`가 전체 세션 로그아웃이면 정책을 명시하고 유지한다.

### Refresh cookie

운영 권장:

```text
Set-Cookie: __Host-refresh_token=...; HttpOnly; Secure; SameSite=Lax; Path=/
```

이행 전략:

- Phase 1에서는 기존 cookie name `refresh_token`을 유지한다.
- Phase 2에서 `__Host-refresh_token`으로 변경할 수 있다.
- cookie name 변경 시 프론트가 직접 cookie를 읽지 않는다면 영향은 작지만, QA와 브라우저 devtools 기준이 바뀌므로 별도 배포 공지가 필요하다.

### Refresh CSRF/Origin 방어

프론트 변경을 만들지 않기 위해 1차는 `Origin`/`Referer` allow-list 검증으로 간다.

검증 정책:

- `/api/v1/auth/refresh`의 `POST` 요청에 적용한다.
- `Origin`이 있으면 `app.cors.allowed-origins`에 포함되는지 확인한다.
- `Origin`이 없고 `Referer`가 있으면 referer origin을 추출하여 allow-list와 비교한다.
- 둘 다 없을 경우:
  - 운영에서는 거부하는 방향을 권장한다.
  - 로컬 개발/테스트에서는 property로 완화할 수 있게 한다.

후속 단계:

- CSRF token cookie + header 방식은 프론트 수정이 필요하므로 별도 plan으로 분리한다.

### Query parameter token

`JwtAuthenticationFilter` 제거 시 `?token=` fallback은 Resource Server 기본 흐름에서 사라진다.

추가로 `/api/v1/auth/refresh`는 현재 커스텀 필터에서 access token 검증을 의도적으로 건너뛴다. Resource Server 전환 후에도 프론트가 만료된 `Authorization` 헤더를 함께 보내는 경우 refresh cookie 기준으로 동작해야 하므로, refresh path에서는 bearer token을 무시하는 resolver 또는 별도 filter chain이 필요하다.

대응:

- 일반 API에서는 `?token=`을 지원하지 않는다.
- SSE/EventSource에서 필요하면 다음 중 하나로 분리한다.
  - 아주 짧은 TTL의 SSE 전용 token 발급 endpoint
  - cookie 기반 SSE 인증
  - 프론트가 EventSource polyfill/fetch stream으로 `Authorization` header를 보낼 수 있게 별도 변경

이번 plan에서는 즉시 제거로 인한 장애를 피하기 위해 실제 사용처를 먼저 확인한다.

## 구현 단계

## 주석 작성 규칙

이번 인증 변경은 보안/인가 경계가 많기 때문에 주석 품질을 코드 품질의 일부로 본다. 단, 현업 수준의 주석은 많은 주석이 아니라 유지보수자가 잘못 바꾸면 위험한 지점을 이해하게 만드는 주석이다.

### 기본 원칙

- 코드가 그대로 말하는 내용을 반복하지 않는다.
  - 나쁜 예: `// tokenHash를 저장한다`
  - 좋은 예: `// DB 유출 시 refresh token 재사용을 막기 위해 원문 대신 hash만 저장한다.`
- 보안 의도와 threat model을 남긴다.
  - 왜 cookie refresh endpoint에서 bearer token을 무시하는지
  - 왜 raw refresh token을 저장하지 않는지
  - 왜 rotated token 재사용 시 family revoke를 하는지
- 임시 호환 로직에는 제거 조건을 적는다.
  - 예: 기존 comma string `roles` claim 호환은 access token TTL이 지난 뒤 제거 가능
- 설정값이 바뀌면 보안 성격이 바뀌는 부분은 주석으로 경고한다.
  - 예: `allow-missing-origin=true`는 local/dev 용도이며 production 기본값이 아니어야 함
- 복잡한 분기에는 “무엇”보다 “왜 이 분기가 필요한지”를 쓴다.
- controller/service/repository 전반에 같은 설명을 반복하지 않는다. 정책 설명은 service 또는 config의 경계 지점에 둔다.
- 로그 메시지와 주석을 섞지 않는다. 로그는 운영 관찰용, 주석은 코드 유지보수용이다.

### 반드시 주석이 필요한 위치

- `RefreshAwareBearerTokenResolver`
  - `/api/v1/auth/refresh`에서 `Authorization` header를 무시하는 이유
  - 만료 access token이 refresh flow를 막으면 안 되는 이유
- `JwtPrincipalAuthenticationConverter`
  - Resource Server 기본 principal이 `Jwt`인데 기존 controller 호환을 위해 `UserPrincipal`을 유지하는 이유
  - `roles` array/comma string 동시 지원의 제거 조건
- `JwtDecoderConfig`
  - issuer/audience validator의 목적
  - HMAC algorithm을 issuer와 decoder에서 명시적으로 맞춰야 하는 이유
- `RefreshTokenHasher`
  - raw token을 DB에 저장하지 않는 이유
  - pepper 또는 HMAC secret 변경 시 기존 refresh session이 무효화되는 영향
- `RefreshSessionService.rotate`
  - rotation 순서
  - row-level lock 또는 transaction boundary의 이유
  - reuse detection이 family revoke로 이어지는 이유
- `RefreshOriginValidator`
  - refresh endpoint가 cookie credential을 쓰기 때문에 Origin/Referer 검증이 필요한 이유
  - local/dev 완화 옵션이 production 기본값이 되어서는 안 되는 이유
- Flyway DDL
  - `token_hash` unique 제약의 보안/무결성 목적
  - `family_id` index의 목적
  - disposable DB 전제로 drop/recreate 하는 이유

### 피해야 할 주석

```java
// access token을 생성한다.
String accessToken = jwtTokenProvider.generateAccessToken(authentication);
```

이런 주석은 코드보다 정보량이 없다. 작성하지 않는다.

```java
// refresh token을 해시한다.
String tokenHash = refreshTokenHasher.hash(rawToken);
```

이 주석도 불필요하다. 대신 정책 경계에 아래처럼 둔다.

```java
// Store only a server-side hash of the refresh token.
// If the database is leaked, the attacker still cannot replay the cookie value.
String tokenHash = refreshTokenHasher.hash(rawToken);
```

### 권장 주석 예시

```java
// Refresh uses an HttpOnly cookie, not the access token.
// Ignore Authorization here so an expired access token cannot block token rotation.
if (isRefreshEndpoint(request)) {
    return null;
}
```

```java
// Keep UserPrincipal as the authentication principal during the Resource Server migration.
// Many controllers depend on @AuthenticationPrincipal UserPrincipal; switching them to Jwt is a separate refactor.
return new JwtUserPrincipalAuthenticationToken(jwt, principal, authorities);
```

```java
// A rotated refresh token being presented again is treated as possible theft.
// Revoke the whole token family so the attacker and legitimate browser both lose this session.
revokeFamily(existingToken.getFamilyId(), RevokeReason.REUSE_DETECTED);
```

```java
// This endpoint is cookie-authenticated, so SameSite alone is not the full CSRF boundary.
// Production rejects unknown origins; tests and local development may opt into allow-missing-origin.
refreshOriginValidator.validate(request);
```

### 문서와 주석의 역할 분리

- 문서에는 전체 설계, trade-off, rollout/rollback 기준을 둔다.
- 코드 주석에는 해당 코드 줄 근처에서만 이해 가능한 보안 의도와 불변 조건을 둔다.
- 주석이 길어져서 정책 문서가 되기 시작하면 문서로 옮기고, 코드에는 짧은 링크/키워드만 남긴다.

### 완료 기준에 추가되는 주석 품질 체크

- 보안 경계 코드에는 의도 주석이 있다.
- 단순 getter/setter, builder, obvious mapping에는 주석이 없다.
- TODO 주석은 owner 또는 제거 조건이 없으면 남기지 않는다.
- “임시”, “나중에” 같은 표현은 구체적인 조건 없이 쓰지 않는다.
- 주석은 구현과 모순되지 않는다. 테스트 수정 시 관련 주석도 함께 확인한다.

### 구현 파일 매핑

예상 변경 파일:

- `api-server/src/main/java/com/java/bukae/config/SecurityConfig.java`
  - `JwtAuthenticationFilter` 기반 access 인증 제거
  - `oauth2ResourceServer().jwt()` 추가
  - refresh path bearer 무시 resolver 연결
- `api-server/src/main/java/com/java/bukae/security/jwt/JwtTokenProvider.java`
  - access token 발급 책임만 유지
  - issuer/audience/nbf/jti/roles array claim 발급
  - refresh token JWT 발급/검증 책임 제거
- `api-server/src/main/java/com/java/bukae/security/jwt/JwtDecoderConfig.java`
  - 신규
  - `NimbusJwtDecoder`
  - issuer/audience/timestamp validator
  - HMAC algorithm 고정
- `api-server/src/main/java/com/java/bukae/security/jwt/JwtPrincipalAuthenticationConverter.java`
  - 신규
  - `Jwt`를 기존 `UserPrincipal` compatible authentication으로 변환
  - `roles` array/comma string 이행 처리
- `api-server/src/main/java/com/java/bukae/security/jwt/RefreshAwareBearerTokenResolver.java`
  - 신규
  - `/api/v1/auth/refresh`에서 `Authorization` header 무시
  - query token 기본 비활성화
- `api-server/src/main/java/com/java/bukae/security/filter/RequestMdcFilter.java`
  - 신규 또는 기존 필터 분리
  - trace id/user email MDC 보존
- `api-server/src/main/java/com/java/bukae/user/entity/auth/RefreshToken.java`
  - raw `tokenValue` 제거
  - `tokenHash`, `familyId`, `expiresAt`, `revokedAt`, `rotatedAt`, `replacedByTokenId`, `lastUsedAt` 추가
- `api-server/src/main/java/com/java/bukae/user/repository/auth/RefreshTokenRepository.java`
  - `findByTokenHash`
  - `findByFamilyId`
  - family revoke query
  - rotation locking query
- `api-server/src/main/java/com/java/bukae/user/service/auth/RefreshSessionService.java`
  - 신규
  - opaque token 발급, hash 저장, rotate, reuse detection, revoke
- `api-server/src/main/java/com/java/bukae/user/service/auth/RefreshTokenHasher.java`
  - 신규
  - HMAC-SHA-256 또는 SHA-256 + pepper
- `api-server/src/main/java/com/java/bukae/user/service/auth/AuthService.java`
  - refresh 재발급 책임을 `RefreshSessionService`로 위임
  - access token 재발급 orchestration만 유지
- `api-server/src/main/java/com/java/bukae/security/handler/OAuth2AuthenticationSuccessHandler.java`
  - refresh session 생성 책임을 service로 위임
- `api-server/src/main/java/com/java/bukae/user/controller/AuthController.java`
  - cookie read/write 계약 유지
  - refresh origin check 연결 위치 확정
- `api-server/src/main/resources/db/migration/V13__recreate_refresh_tokens_for_hashed_sessions.sql`
  - disposable DB 전제의 최종 `refresh_tokens` schema

### Phase 0. 사전 조사와 안전장치

- [ ] `JwtAuthenticationFilter.resolveToken()`의 query token 사용처를 찾는다.
  - `../bukae_client`는 수정하지 않고 read-only 조사만 수행한다.
  - backend 문서/Swagger/SSE endpoint 사용 여부를 확인한다.
- [ ] 현재 refresh 응답 JSON shape가 프론트에서 어떻게 사용되는지 확인한다.
  - `refreshToken`은 현재 `TokenResponse`에 없으므로 프론트가 JSON refresh token을 기대하지 않는지 확인한다.
- [ ] 기존 JWT access token claim을 decode하는 프론트 코드가 있는지 확인한다.
- [ ] 현재 운영 env의 `APP_COOKIE_SAME_SITE`, `APP_COOKIE_SECURE`, `APP_JWT_ACCESS_TOKEN_EXPIRATION_MS`, `APP_JWT_REFRESH_TOKEN_EXPIRATION_MS` 값을 기록한다.
- [ ] 현재 DB 운용 모드를 확인한다.
  - disposable DB이면 데이터 보존 migration 대신 clean schema 재생성을 기본 경로로 둔다.
  - 현재 entity 기준 `tokenValue`는 non-null/unique로 선언되어 있으므로 최종 entity에서는 raw token column 자체를 제거하거나 nullable legacy column으로만 둔다.
  - Flyway 초기 migration에 `refresh_tokens` DDL이 없을 수 있으므로, `refresh_tokens` 최종 DDL은 이번 변경에서 명시적으로 고정한다.
- [ ] 이번 변경의 feature flag를 정의한다.
  - `app.security.resource-server.enabled`
  - `app.security.refresh.origin-check.enabled`
  - `app.security.refresh-token.hash-storage.enabled`는 운영 data migration이 필요할 때만 둔다. 현재 disposable DB 전제에서는 필수 flag가 아니다.

완료 기준:

- 프론트 변경 필요 여부가 문서화된다.
- query token 제거/유지 판단이 정리된다.
- rollback flag와 env 기본값이 정해진다.

### Phase 1. Resource Server JWT 검증 도입

- [ ] `JwtTokenProvider`를 발급 책임 중심으로 축소할 설계를 확정한다.
  - access token 발급은 유지한다.
  - access token 검증/Authentication 생성은 Resource Server로 이동한다.
  - refresh token 발급은 Phase 2에서 opaque token service로 이동한다.
- [ ] `SecurityConfig`에 `oauth2ResourceServer().jwt()`를 추가한다.
- [ ] `JwtDecoder` bean을 추가한다.
  - HMAC secret 기반 `NimbusJwtDecoder`를 사용한다.
  - issuer 쪽 signing algorithm과 decoder 쪽 `MacAlgorithm`을 동일하게 고정한다.
  - `issuer` validator를 추가한다.
  - `audience` validator를 추가한다.
  - timestamp validator clock skew를 명시한다.
- [ ] `JwtAuthenticationConverter`를 추가한다.
  - 신규 `roles: ["ROLE_USER"]` 처리
  - 기존 `roles: "ROLE_USER,ROLE_ADMIN"` 처리
  - `email` claim 처리
  - 기존 `UserPrincipal` 호환 여부 확정
- [ ] `BearerTokenResolver` 또는 security matcher 분리를 추가한다.
  - 일반 API는 `Authorization` header만 token source로 인정한다.
  - `/api/v1/auth/refresh`는 `Authorization` header를 무시하고 cookie refresh만 수행한다.
  - query parameter token은 이 단계에서 기본 비활성화한다.
- [ ] `JwtAuthenticationEntryPoint`, `JwtAccessDeniedHandler`가 Resource Server exception 흐름에서도 동일한 error response를 내는지 확인한다.
- [ ] `JwtAuthenticationFilter`에서 JWT 인증 책임을 제거한다.
  - MDC trace filter 역할이 필요하면 별도 `RequestMdcFilter`로 분리한다.
  - 악성 봇 차단 inline filter는 `SecurityConfig`에 남기거나 별도 filter로 분리한다.
- [ ] `/api/v1/auth/refresh`에서 만료 access token header가 와도 refresh cookie 기준으로 동작하는지 확인한다.

완료 기준:

- 보호 API는 `Authorization: Bearer` access token으로 정상 인증된다.
- 잘못된 access token은 401로 떨어진다.
- 권한 부족은 403으로 떨어진다.
- `@AuthenticationPrincipal` 사용 controller가 깨지지 않는다.
- 기존 refresh endpoint path/response shape는 유지된다.
- `hasRole("ADMIN")` 등 기존 role 기반 인가가 유지된다.
- Resource Server 전환 후 401/403 응답 shape가 기존 Security error contract와 크게 달라지지 않는다.

### Phase 2. Access token claim 표준화

- [ ] `application.properties`에 issuer/audience 설정을 추가한다.

```properties
app.jwt.issuer=${APP_JWT_ISSUER:https://api.bukae.app}
app.jwt.audience=${APP_JWT_AUDIENCE:bukae-api}
app.jwt.clock-skew-seconds=${APP_JWT_CLOCK_SKEW_SECONDS:60}
```

- [ ] access token 발급 시 claim을 보강한다.
  - `iss`
  - `aud`
  - `nbf`
  - `jti`
  - array `roles`
- [ ] 이행 기간 동안 기존 comma string roles도 decoder가 허용하도록 한다.
- [ ] JWT claim 관련 단위 테스트를 추가한다.
- [ ] OpenAPI/Auth docs를 갱신한다.

완료 기준:

- 신규 access token이 issuer/audience 검증을 통과한다.
- issuer/audience가 틀린 token은 401이다.
- 기존 access token과의 TTL 이행 기간 정책이 명확하다.

### Phase 3. Refresh token opaque/hash 저장 전환

- [ ] `RefreshTokenService` 또는 `RefreshSessionService`를 신설한다.
  - raw token 생성
  - hash 계산
  - rotate
  - reuse detection
  - revoke family
- [ ] `RefreshTokenHasher`를 신설한다.
  - `SHA-256(raw + pepper)` 또는 HMAC-SHA-256 방식 사용
  - pepper는 env로 관리한다.
- [ ] `RefreshToken` entity를 확장한다.
  - 기존 `tokenValue` 원문 저장 필드는 제거하거나 legacy 전용 nullable 필드로 격하한다.
  - `tokenHash`
  - `familyId`
  - `expiresAt` 또는 기존 `expiryDate` 정리
  - `revokedAt`
  - `rotatedAt`
  - `replacedByTokenId`
  - `lastUsedAt`
  - optional `userAgentHash`
  - optional `ipHash`
- [ ] Flyway migration을 추가한다.
  - disposable DB 전제에서는 `refresh_tokens`를 최종 형태로 drop/recreate 하는 단순 migration을 우선한다.
  - 데이터 보존이 필요한 환경이 생기면 그때 additive migration으로 분기한다.
  - 최종 schema에서는 `token_hash`가 unique/not-null이어야 한다.
  - raw refresh token 저장 column은 최종 schema에 두지 않는다.
- [ ] Repository query를 raw token 조회에서 hash 조회로 바꾼다.
  - `findByTokenValue` 제거 또는 deprecated
  - `findByTokenHash`
  - `findByFamilyId`
  - `revokeFamily`
- [ ] `AuthService.reissue()`를 hash 기반으로 바꾼다.
  - raw token stateless JWT 검증 제거
  - hash lookup
  - expiry/revoked/rotated 검증
  - reuse detection
  - rotate
- [ ] `OAuth2AuthenticationSuccessHandler`에서 refresh token 저장 로직을 service로 위임한다.
- [ ] `AuthController.refreshToken()`은 cookie raw token을 service에 넘기고, 새 raw token만 Set-Cookie로 내려준다.

완료 기준:

- DB에 신규 refresh token 원문이 저장되지 않는다.
- refresh 성공 시 기존 token은 재사용 불가 상태가 된다.
- 같은 refresh token을 두 번 쓰면 token family가 revoke된다.
- logout 시 cookie 삭제와 DB revoke가 모두 수행된다.
- 기존 프론트 refresh 호출은 그대로 동작한다.

### Phase 4. Refresh endpoint Origin/Referer 방어

- [ ] `RefreshOriginValidator` 또는 filter를 추가한다.
- [ ] allow-list는 `app.cors.allowed-origins`를 재사용하거나 별도 property로 둔다.
- [ ] 운영 기본값은 enabled로 한다.
- [ ] local/dev/test 완화 옵션을 둔다.

```properties
app.security.refresh.origin-check.enabled=${APP_SECURITY_REFRESH_ORIGIN_CHECK_ENABLED:true}
app.security.refresh.origin-check.allow-missing=${APP_SECURITY_REFRESH_ORIGIN_CHECK_ALLOW_MISSING:false}
```

- [ ] `/api/v1/auth/refresh`에만 적용한다.
- [ ] 실패 시 403 또는 명확한 auth error code를 반환한다.

완료 기준:

- 허용 origin refresh는 성공한다.
- 허용되지 않은 origin refresh는 차단된다.
- header가 없는 요청의 dev/prod 정책이 테스트로 고정된다.
- 프론트에는 추가 header 요구가 없다.

### Phase 5. Query token 축소 전략 확정

- [ ] `?token=` 실제 사용처를 기준으로 제거 가능 여부를 결정한다.
- [ ] 사용처가 없으면 Resource Server 전환과 함께 제거한다.
- [ ] 사용처가 있으면 SSE 전용 short-lived token plan을 별도 active plan으로 분리한다.
- [ ] `app.oauth2.access-token-query-enabled`는 기본 false 유지, 운영 false 확인.

완료 기준:

- 일반 API 인증에서 query token을 권장하지 않는 정책이 문서화된다.
- 제거 시나리오와 유지 시나리오의 프론트 영향이 명확하다.

### Phase 6. OAuth authorization request cookie hardening

이번 plan의 필수 배포 범위는 아니지만, 보안 구조상 후속 작업으로 등록한다.

- [ ] `CookieUtils.serialize/deserialize`의 Java native serialization 사용처를 `HttpCookieOAuth2AuthorizationRequestRepository`로 한정한다.
- [ ] JSON DTO 기반 authorization request cookie로 교체한다.
- [ ] cookie payload에 HMAC signature를 붙인다.
- [ ] 서명 검증 실패 시 OAuth2 login flow를 실패 처리하고 cookie를 삭제한다.
- [ ] 필요 시 authorization request 전체를 cookie에 담지 않고 server-side short-lived state 저장소로 전환한다.

완료 기준:

- client-provided Java serialized object deserialization이 제거된다.
- OAuth2 login 성공/실패/redirect URI 검증 흐름이 기존과 동일하게 동작한다.

## PR / 커밋 분리 권장

이번 변경은 인증 핵심부라 한 번에 너무 크게 섞으면 원인 추적이 어려워진다. 구현은 다음 단위로 나눈다.

### PR 1. Resource Server access 인증 전환

포함:

- `oauth2ResourceServer().jwt()`
- `JwtDecoder`
- `JwtPrincipalAuthenticationConverter`
- refresh path bearer 무시
- query token 기본 비활성화
- 401/403 응답 호환

제외:

- refresh token DB schema 변경
- opaque refresh token 전환

목표:

- access token 검증 방식만 표준화한다.
- refresh flow는 기존 JWT refresh token으로 유지한다.

### PR 2. Access token claim 표준화

포함:

- issuer/audience/nbf/jti
- roles array
- 기존 roles comma string 이행 지원

목표:

- Resource Server validator가 검증할 표준 claim을 고정한다.

### PR 3. Refresh session 재설계

포함:

- `refresh_tokens` drop/recreate migration
- opaque refresh token
- hash storage
- rotation
- reuse detection
- family revoke

목표:

- refresh token 원문 저장 제거
- refresh session state를 명확히 모델링

### PR 4. Refresh endpoint Origin/Referer 방어

포함:

- Origin/Referer validator
- dev/test 완화 property
- refresh endpoint 테스트

목표:

- 프론트 변경 없이 cookie refresh endpoint의 CSRF 방어 수준을 올린다.

### PR 5. OAuth authorization request cookie hardening

포함:

- Java native serialization 제거
- JSON + HMAC signed cookie

목표:

- client-provided serialized object deserialization 제거

## DB 마이그레이션 설계

### 현재 전제

DB는 아직 운영 데이터 보존 대상이 아니므로, 이번 변경에서는 보수적인 무중단 migration보다 최종 모델을 명확히 만드는 것이 우선이다.

원칙:

- 이미 공유된 과거 migration 파일은 수정하지 않는다.
- 새 Flyway version에서 `refresh_tokens`를 최종 형태로 재정의한다.
- 배포 전후 기존 refresh session은 전량 만료되어도 된다.
- 사용자는 다시 로그인하면 된다.
- 운영 데이터 보존 요구가 생기기 전까지는 legacy `token_value` 호환 코드를 오래 들고 가지 않는다.

### 권장 migration 전략

선택 A: Flyway 기반 drop/recreate

```sql
DROP TABLE IF EXISTS refresh_tokens;

CREATE TABLE refresh_tokens (
    id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    user_id uuid NOT NULL,
    token_hash varchar(128) NOT NULL,
    family_id uuid NOT NULL,
    expires_at timestamp NOT NULL,
    revoked_at timestamp,
    rotated_at timestamp,
    replaced_by_token_id bigint,
    last_used_at timestamp,
    user_agent_hash varchar(128),
    ip_hash varchar(128),
    created_at timestamp,
    updated_at timestamp
);

CREATE UNIQUE INDEX ux_refresh_tokens_token_hash
    ON refresh_tokens(token_hash);

CREATE INDEX idx_refresh_tokens_user_id
    ON refresh_tokens(user_id);

CREATE INDEX idx_refresh_tokens_family_id
    ON refresh_tokens(family_id);

CREATE INDEX idx_refresh_tokens_expires_at
    ON refresh_tokens(expires_at);
```

선택 B: 개발/검증 환경에서 schema 재생성

```properties
spring.jpa.hibernate.ddl-auto=create
```

이 방식은 빠른 로컬 검증에는 유용하지만, repo에 남는 schema contract가 약해진다. 따라서 최종적으로는 Flyway DDL을 남기는 선택 A를 권장한다.

### 데이터 보존이 필요해질 경우의 대안

지금은 기본 경로가 아니지만, 나중에 운영 데이터 보존 요구가 생기면 아래 additive migration으로 전환한다.

```sql
ALTER TABLE refresh_tokens
    ADD COLUMN token_hash varchar(128),
    ADD COLUMN family_id uuid,
    ADD COLUMN revoked_at timestamp,
    ADD COLUMN rotated_at timestamp,
    ADD COLUMN replaced_by_token_id bigint,
    ADD COLUMN last_used_at timestamp,
    ADD COLUMN user_agent_hash varchar(128),
    ADD COLUMN ip_hash varchar(128);

-- 실제 schema에서 token_value가 NOT NULL이면 아래 정책 중 하나를 선택한다.
-- 선택 A: 이행 기간 동안 token_value를 nullable로 완화한다.
-- ALTER TABLE refresh_tokens ALTER COLUMN token_value DROP NOT NULL;
-- 선택 B: token_value에는 raw token 대신 'hash:' || token_hash 같은 non-sensitive placeholder를 저장한다.

CREATE UNIQUE INDEX ux_refresh_tokens_token_hash
    ON refresh_tokens(token_hash)
    WHERE token_hash IS NOT NULL;

CREATE INDEX idx_refresh_tokens_family_id
    ON refresh_tokens(family_id);
```

## 테스트 계획

### Unit tests

- `JwtTokenProvider` access token claim 발급 테스트
- `JwtDecoder` issuer/audience/expiry/nbf 검증 테스트
- `JwtAuthenticationConverter` roles array/comma string 호환 테스트
- `RefreshTokenHasher` deterministic hash 테스트
- `RefreshSessionService` rotation 테스트
- refresh token reuse detection 테스트
- revoked/expired token 거부 테스트
- Origin/Referer validator 테스트

### Slice / integration tests

- 보호 API no token -> 401
- 보호 API invalid token -> 401
- 보호 API valid token -> 200
- admin API `ROLE_USER` -> 403
- admin API `ROLE_ADMIN` -> 200
- `/api/v1/auth/refresh` valid cookie + expired Authorization header -> 200
- `/api/v1/auth/refresh` valid cookie -> 200 + Set-Cookie
- `/api/v1/auth/refresh` missing cookie -> 401
- `/api/v1/auth/refresh` reused token -> 401 and family revoked
- `/api/v1/auth/refresh` disallowed origin -> 403
- `/api/v1/auth/logout` -> DB revoke + cookie delete

### Manual smoke

```text
1. 로컬 프론트에서 OAuth2 로그인
2. refresh cookie 생성 확인
3. /api/v1/auth/session 또는 인증 API 호출 성공 확인
4. access token 만료 후 /api/v1/auth/refresh 성공 확인
5. refresh 후 이전 access token 교체 확인
6. 로그아웃 후 refresh 실패 확인
```

### 검증 명령

```bash
python3 scripts/check_agent_docs.py
cd api-server && ./gradlew test
```

## 롤백 전략

### Resource Server 전환 롤백

- 기존 `JwtAuthenticationFilter` 경로는 제거했다.
- 문제가 생기면 feature flag로 런타임 전환하기보다 이전 검증 image 또는 git rollback으로 복구한다.
- 현재 DB는 disposable 전제이므로 refresh session은 모두 무효화하고 재로그인을 요구하는 방식이 가장 단순하다.

### Refresh hash 저장 롤백

- 현재 DB는 disposable 전제이므로 raw `token_value` 기반 호환 롤백은 우선순위가 낮다.
- 문제가 생기면 코드 rollback 후 DB를 다시 create/drop 또는 이전 image 기준 schema로 재생성한다.
- 기존 refresh session은 모두 무효화하고 재로그인을 요구한다.
- 운영 데이터 보존 요구가 생긴 뒤에는 별도 additive migration/feature flag 전략을 다시 설계한다.

### Origin check 롤백

- `app.security.refresh.origin-check.enabled=false`로 즉시 비활성화 가능하게 한다.

## 배포 순서

1. query token, refresh JSON, JWT decode 프론트 사용처를 read-only로 확인한다.
2. Resource Server 검증 도입, 기존 access token 발급 유지
3. issuer/audience/jti/nbf claim 발급 시작
4. `refresh_tokens` 최종 schema drop/recreate migration 추가
5. opaque refresh token + hash 저장 + rotation/reuse detection 도입
6. Origin/Referer check 활성화
7. 로컬/스테이징 DB 재생성 후 전체 테스트
8. 기존 refresh session 무효화 공지 후 배포
9. query token 사용 여부 최종 정리

## 관찰 지표

- `/api/v1/auth/refresh` success/failure count
- invalid refresh token error count
- token reuse detection count
- JWT validation failure count by reason
  - expired
  - invalid signature
  - invalid issuer
  - invalid audience
  - malformed
- 401/403 response count by endpoint
- OAuth2 login success/failure count
- Set-Cookie emission count

## 문서 갱신 대상

- `docs/product/frontend-contract-change-2026-05-12.md`
  - 프론트 변경 없음/주의사항 정리
- `docs/product/frontend-api-contract.md`
  - auth refresh response와 cookie 계약 정리
- `api-server/src/main/java/com/java/bukae/user/controller/docs/AuthControllerDocs.java`
  - refresh token은 JSON body가 아니라 HttpOnly cookie로만 갱신된다는 설명 유지
- Swagger/OpenAPI
  - refresh endpoint credential requirement 표시

## 리스크와 판단

### `@AuthenticationPrincipal UserPrincipal` 호환성

Resource Server 기본 principal은 `Jwt`다. 현재 controller가 `UserPrincipal`을 기대하는 경우가 있으므로 가장 중요한 호환성 지점이다.

선택지:

- `JwtAuthenticationConverter`에서 `UserPrincipal` principal을 가진 token을 생성한다.
- controller를 `Jwt` 또는 custom annotation 기반으로 바꾼다.

프론트 영향과 controller 수정 범위를 줄이기 위해 1차는 `UserPrincipal` 호환 converter를 권장한다.

### HMAC 유지 vs RSA 전환

RSA/EC가 구조 설명에는 더 좋지만, 이번 목표는 인프라 추가 없이 안정 전환이다. HMAC 기반 `NimbusJwtDecoder`만으로도 Resource Server 표준 흐름을 사용할 수 있다.

RSA/EC 전환은 다음 조건이 충족된 뒤 진행한다.

- Resource Server 전환 안정화
- env secret 배포 경로 정리
- key rotation 정책 문서화

### Refresh token JWT 제거

Refresh token은 서버 DB 상태와 rotation/reuse detection이 핵심이므로 JWT일 필요가 작다. opaque random token이 더 단순하고 DB hash 저장과 잘 맞는다.

### CSRF token header 미도입

CSRF header 방식이 더 강하지만 프론트 변경이 필요하다. 이번 plan은 프론트 변경 최소화가 목적이므로 Origin/Referer 검증을 먼저 적용한다.

## 완료 기준

- API 인증이 커스텀 JWT 필터가 아니라 Spring OAuth2 Resource Server JWT 검증으로 동작한다.
- access token은 issuer/audience/expiration/not-before 검증을 통과해야만 인증된다.
- refresh token 원문은 신규 row에 저장되지 않는다.
- refresh token rotation과 reuse detection이 테스트로 고정된다.
- `/api/v1/auth/refresh`는 프론트 추가 변경 없이 동작한다.
- refresh endpoint에 Origin/Referer allow-list 방어가 적용된다.
- query parameter token 정책이 제거 또는 별도 SSE 전용 경로로 분리된다.
- `python3 scripts/check_agent_docs.py`와 `cd api-server && ./gradlew test`가 통과한다.
