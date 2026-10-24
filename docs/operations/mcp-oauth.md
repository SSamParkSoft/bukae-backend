# MCP OAuth 운영 준비

M1은 사용자 권한 위임과 연결 관리 단계다. 실제 분석·인사이트 도구는 아직 제공하지 않는다. 기본 설정은 OFF이며, 이 문서는 운영 SQL 적용이나 배포 승인을 대신하지 않는다.

## 설정과 준비 순서

1. `ops/database/2026-10-24-mcp-oauth.sql`의 additive DDL을 승인된 배포 절차로 적용한다. 새 JPA entity의 schema 검증 때문에 인증을 OFF로 배포하더라도 테이블을 먼저 준비한다.
2. 고정 HTTPS issuer와 `/mcp` resource, 공개 Host, 지속 보관할 서명·암호화 키를 준비한다.
3. 설치별 confidential client를 등록한다. 공용 secret을 여러 사용자에게 배포하지 않는다.
4. backend 인증·전송과 frontend 연결 관리 화면을 제한된 환경에서 검증한 뒤 활성화한다. 실제 외부 AI 앱별 설치 수용 검증은 별도로 수행한다.

기존 Google OAuth client에서 backend origin의 `/login/oauth2/code/google` callback이 허용되는지 확인한다. MCP 로그인은 같은 backend origin의 짧은 session과 서명된 provider state를 사용하고 `/mcp-auth/resume`으로 돌아온다. 일반 웹 로그인은 기존 frontend finalize 경로를 유지한다.

| 설정 | 의미 |
| --- | --- |
| `MCP_ENABLED` | MCP 전송 활성화. 기본 `false` |
| `MCP_AUTH_ENABLED` | 위임 인증 활성화. 기본 `false`; 전송 활성화도 필요 |
| `MCP_ALLOWED_HOSTS` | 전송에서 허용할 Host. 기본값은 로컬 개발 주소 |
| `MCP_AUTH_ISSUER` | 경로 없는 고정 HTTPS origin |
| `MCP_AUTH_RESOURCE` | issuer 뒤에 `/mcp`를 붙인 정확한 URI |
| `MCP_AUTH_SIGNING_KEY_JWK` | 현재 서명에 사용할 private RSA JWK와 고유 `kid` |
| `MCP_AUTH_ENCRYPTION_KEY` | OAuth credential 저장용 256-bit 키의 Base64 값 |
| `MCP_AUTH_PREVIOUS_PUBLIC_JWKS` | 서명 키 교체 시 이전 public key들을 담는 JWK Set. 없으면 비워 둠 |

키는 재시작 때 새로 만들지 않는다. 암호화 키를 바꾸면 기존 저장 credential을 읽을 수 없으므로, 서명 키 교체와 구분한다. 서명 키 교체 시 이전 public key는 기존 access token의 최대 유효기간 동안 유지한다.

## 운영자 전용 provisioning

`api-server`에서 다음 task를 명시적으로 실행한다. 일반 build/test/애플리케이션 시작에서는 실행되지 않는다.

```sh
./gradlew --no-daemon mcpProvision -Poperation=keys
./gradlew --no-daemon mcpProvision -Poperation=client
```

`keys`는 키를 생성해 출력하며 DB에 접근하지 않는다. 출력은 비밀 저장소로 옮기고 일반 CI 로그에 남기지 않는다. `client`는 아래 환경 변수로 지정한 DB에 **새 client를 저장**하고 client ID와 최초 secret을 출력한다. 실제 운영 DB 실행에는 별도 승인이 필요하다.

- `MCP_PROVISION_CLIENT_NAME`: 사용자에게 표시할 앱 이름
- `MCP_PROVISION_REDIRECT_URI`: 정확히 등록할 HTTPS callback
- `MCP_PROVISION_AUTH_METHOD`: `client_secret_basic` 또는 `client_secret_post`
- `MCP_PROVISION_JDBC_URL`, `MCP_PROVISION_DB_USER`, `MCP_PROVISION_DB_PASSWORD`: 대상 DB 접속 정보

지원 grant는 authorization code와 refresh뿐이다. PKCE S256과 동의가 필수이며, 현재 scope는 `reference:read`다. Code는 5분, access token은 10분, refresh token은 발급·교체 시점부터 7일이다. refresh는 매번 회전하며 연결의 유효기간도 현재 refresh 만료 시각에 맞춰 갱신한다. 최초 연결일부터 계산하는 별도의 최대 수명은 없다. 7일간 토큰 갱신이 없으면 재인증이 필요하다. 외부 앱의 자동 갱신도 포함하므로 사용자 활동을 추적하는 정책과는 다르다.

미배포 M1의 이전 30일 설정으로 만든 개발용 client는 새 7일 정책으로 다시 준비해야 한다. 시작 시 등록 client의 token 설정을 검증하며 기존 client를 묵시적으로 수정하지 않는다. 운영 DB provisioning은 별도 승인 절차를 따른다.

authorize·code 교환·refresh 요청에는 모두 설정된 `/mcp` URI와 같은 `resource`를 하나씩 전송해야 한다. scope를 새로 늘리려면 사용자 동의가 필요하다. 현재 구현은 `reference:read` 이외의 scope를 지원하지 않는다.

## 연결 관리 화면

frontend 빌드 시 `NEXT_PUBLIC_MCP_ENABLED=true`를 설정해야 설정 창의 ‘연결된 앱’이 노출된다. 기본값은 OFF다. BFF에는 `MCP_APP_ORIGIN`을 frontend의 정확한 origin으로 설정한다. 이 값이 없거나 Origin·CSRF 검증이 실패하면 연결 해제를 거부한다.

연결 관리 API는 기존 웹 인증을 사용한다.

- `GET /api/v1/me/mcp-connections`: 자신의 활성 연결 목록
- `DELETE /api/v1/me/mcp-connections/{id}`: 자신의 연결 해제. 이미 해제한 자신의 연결도 204; 타인/존재하지 않는 ID는 동일한 404

MCP token은 기존 웹 API나 연결 관리 API의 로그인 수단이 아니다. 웹 JWT·쿠키도 `/mcp`의 인증 수단이 아니다.

## 철회와 중지

연결 해제는 이후 MCP 요청과 토큰 재발급을 거부한다. 이미 접수된 작업이나 외부 앱에 전달된 결과는 회수하지 않는다. 웹 로그아웃과 MCP 연결 해제는 별개다.

클라이언트는 refresh 요청을 직렬화해야 한다. 소모된 refresh를 재사용하면 해당 family가 철회되므로, 동시에 발급받은 토큰도 이후 사용할 수 없다. 응답 유실 뒤 같은 refresh를 재시도하는 경우에도 재연결이 필요할 수 있다.

문제 발생 시 `MCP_AUTH_ENABLED=false`, `MCP_ENABLED=false`로 차단하고 frontend도 OFF로 다시 빌드한다. 테이블 삭제나 기존 웹 인증 변경으로 복구하지 않는다. 일시 중지와 저장된 연결의 영구 철회는 다른 운영 작업이다.

## 만료 인증 데이터 정리

MCP 인증이 ON일 때 매일 04:00 UTC에 전용 정리 작업이 실행된다. 각 정리 단계는 250행씩 최대 20회 처리한다. 한 번에 처리하지 못한 기록은 다음 실행에서 이어서 정리하며, 실제 인증 만료는 정리 작업을 기다리지 않고 요청 시 검사한다. OFF에서는 전용 정리 작업도 실행하지 않는다.

- 종료된 grant의 암호화 credential·토큰 lookup·소모 refresh 기록과 더 이상 필요한 grant가 없는 동의 기록을 정리한다. 만료된 access token lookup도 별도로 정리한다.
- 사용 중인 family의 소모 refresh 해시와 사용된 authorization code의 조회 근거는 과거 토큰의 만료 시각만으로 삭제하지 않는다. 계속 갱신된 연결에서도 재사용 탐지가 가능해야 한다.
- grant와 consent의 `mcp_cleanup_after`는 인덱스로 정리 후보를 좁히는 값이다. 삭제 권한으로 사용하지 않으며, 계정→연결→grant 순서로 잠근 뒤 현재 토큰과 family를 확인한다. 새 갱신·재연결·동의와 경쟁하더라도 유효한 인증 데이터를 지우지 않는다. 살아 있는 grant 때문에 유지한 consent는 하루 뒤 다시 확인한다. 각 SQL은 5초, 잠금 대기는 2초로 제한한다.
- 연결의 최소 메타데이터는 동일 연결 ID 재사용과 이미 해제한 연결의 DELETE 204 계약을 위해 유지한다. 이 행에는 raw token이 없으며, 만료 기록 정리를 위해 사용자의 유효한 연결을 해제하지 않는다.
- 물리적으로 계정이 삭제되어 연결이 사라진 grant도 마지막 credential 만료 후 정리된다. 등록 client와 서명·암호화 키는 자동 삭제 대상이 아니다.

정리 실패는 로그에서 확인하고 다음 실행에서 재시도한다. 운영 적용 전에는 변경된 additive SQL과 애플리케이션 버전을 함께 준비한다. 기존 웹 로그인 토큰 저장소와 정리 스케줄러는 별도로 유지한다.
