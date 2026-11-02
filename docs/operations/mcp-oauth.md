# MCP OAuth 운영 준비

M1 인증·연결 관리와 M2 분석·기획 인사이트 조회 4종이 구현되어 있다. 현재 기획 인사이트 조회는 일시 중지하며 MCP 인증·전송이 ON이면 기본으로 `list_reference_analyses`, `get_reference_analysis` 2종만 제공한다. M3는 공개 주소·배포 설정·호출 제한·앱별 실제 연결을 준비하는 단계다. 기본 설정은 OFF이며, 이 문서는 운영 SQL 적용이나 배포 승인을 대신하지 않는다.

`list_reference_analyses`의 선택 `platform`은 `INSTAGRAM`, `YOUTUBE`, `TIKTOK` 중 하나다. 생략하면 전체 플랫폼을 조회하며 `status`, `categoryId`, `sort`, 페이지 조건과 함께 적용한다. HTTP `GET /api/v1/reference-analyses`도 같은 선택 query parameter를 사용한다. 필터는 소유자·공개 계약 제한과 함께 DB 조회 및 전체 개수에 적용된다.

## 설정과 준비 순서

1. `ops/database/2026-10-24-mcp-oauth.sql`의 additive DDL을 승인된 배포 절차로 적용한다. 새 JPA entity의 schema 검증 때문에 인증을 OFF로 배포하더라도 테이블을 먼저 준비한다. SQL 전체를 하나의 트랜잭션으로 실행하며, 일부 CREATE만 따로 적용하지 않는다.
2. 고정 HTTPS issuer와 `/mcp` resource, 공개 Host, 지속 보관할 서명·암호화 키를 준비한다.
3. URL-only 연결은 아래 DCR 설정을 사용한다. 기존 설치별 confidential client는 유지하며, 공용 secret을 여러 사용자에게 배포하지 않는다.
4. backend 인증·전송과 frontend 연결 관리 화면을 제한된 환경에서 검증한 뒤 활성화한다. 실제 외부 AI 앱별 설치 수용 검증은 별도로 수행한다.

기존 Google OAuth client에서 backend origin의 `/login/oauth2/code/google` callback이 허용되는지 확인한다. MCP 로그인은 같은 backend origin의 짧은 session과 서명된 provider state를 사용하고 `/mcp-auth/resume`으로 돌아온다. 일반 웹 로그인은 기존 frontend finalize 경로를 유지한다.

OAuth 테이블 6개는 backend JDBC 전용이다. SQL은 테이블 생성과 동시에 RLS를 켜고 `PUBLIC` 및 존재하는 `anon`·`authenticated`의 모든 테이블 권한을 회수한다. Supabase public schema의 기존 기본 권한이 새 인증 테이블에 상속되어도 브라우저 Data API에 노출되지 않게 하기 위함이다. 클라이언트용 RLS policy와 `FORCE ROW LEVEL SECURITY`는 추가하지 않는다. 기존 업무 테이블·전역 default ACL은 바꾸지 않는다.

적용 전 실제 backend DB 역할을 확인한다. 이 SQL은 backend 역할이 테이블 owner이거나 적절한 테이블 권한과 RLS 우회 권한을 가진 배포 구성을 전제로 한다. 별도 일반 JDBC 역할에 단순 DML 권한만 주면 policy가 없는 RLS에서 거부되므로, 해당 구성은 적용 전에 별도 권한 설계가 필요하다. 비 superuser owner의 저장·갱신·정리와 Supabase 역할이 없는 일반 PostgreSQL 설치를 실제 PostgreSQL 테스트로 확인했다.

| 설정 | 의미 |
| --- | --- |
| `MCP_ENABLED` | MCP 전송 활성화. 기본 `false` |
| `MCP_AUTH_ENABLED` | 위임 인증 활성화. 기본 `false`; 전송 활성화도 필요 |
| `MCP_IDEATION_READ_ENABLED` | 기획 인사이트 조회 2종 등록. 기본 `false`; `true`로 배포하면 기존 구현으로 복구 |
| `MCP_ALLOWED_HOSTS` | 전송에서 허용할 Host. 기본값은 로컬 개발 주소 |
| `MCP_AUTH_ISSUER` | 경로 없는 고정 HTTPS origin |
| `MCP_AUTH_RESOURCE` | issuer 뒤에 `/mcp`를 붙인 정확한 URI |
| `MCP_AUTH_SIGNING_KEY_JWK` | 현재 서명에 사용할 private RSA JWK와 고유 `kid` |
| `MCP_AUTH_ENCRYPTION_KEY` | OAuth credential 저장용 256-bit 키의 Base64 값 |
| `MCP_AUTH_PREVIOUS_PUBLIC_JWKS` | 서명 키 교체 시 이전 public key들을 담는 JWK Set. 없으면 비워 둠 |
| `MCP_DCR_ENABLED` | 신규 자동 등록·metadata 광고 활성화. 기본 `false`; MCP 인증·전송 ON 필요 |
| `MCP_DCR_MAX_BODY_BYTES` | 등록 본문 최대 크기. 기본 16,384; 허용 1–65,536 bytes |
| `MCP_DCR_PER_IP_PER_MINUTE` | IP당 분당 등록 시도. 기본 10; 허용 1–10,000 |
| `MCP_DCR_GLOBAL_PER_MINUTE` | 프로세스 전체 분당 등록 시도. 기본 60; 허용 1–10,000 |
| `MCP_DCR_MAX_CLIENTS` | DB의 DCR 등록 총량 상한. 기본 10,000; 허용 1–100,000 |

키는 재시작 때 새로 만들지 않는다. 암호화 키를 바꾸면 기존 저장 credential을 읽을 수 없으므로, 서명 키 교체와 구분한다. 서명 키 교체 시 이전 public key는 기존 access token의 최대 유효기간 동안 유지한다.

## M3 공개 주소와 배포 입력

공개 주소는 `https://mcp.bukae.co.kr/mcp`다. 기존 웹 API 주소 `https://api.bukae.co.kr`와 frontend의 API base URL은 유지한다.

| GitHub production Variables | 값 |
| --- | --- |
| `MCP_ENABLED`, `MCP_AUTH_ENABLED` | 준비 중 둘 다 `false`; 제한 연결 검증 시작 시 둘 다 `true` |
| `MCP_IDEATION_READ_ENABLED` | 일시 중지는 `false`; 기획 조회 복구 시에만 `true` |
| `MCP_ALLOWED_HOSTS` | `mcp.bukae.co.kr` |
| `MCP_AUTH_ISSUER` | `https://mcp.bukae.co.kr` |
| `MCP_AUTH_RESOURCE` | `https://mcp.bukae.co.kr/mcp` |
| `MCP_DCR_ENABLED` | 호환 버전 초기 배포는 `false`; 승인된 앱별 연결 검증 때 `true` |

GitHub production Secrets에는 `MCP_AUTH_SIGNING_KEY_JWK`, `MCP_AUTH_ENCRYPTION_KEY`를 저장한다. 키 교체 때만 public key 집합인 `MCP_AUTH_PREVIOUS_PUBLIC_JWKS`를 Variables에 추가한다. private JWK는 한 줄 JSON이어야 한다. 실제 키·client secret·사용자 계정 정보는 문서·테스트 fixture·빌드 로그에 기록하지 않는다.

`deploy-api.yml` → `build_api_ssm_parameters.sh` → 컨테이너 env 전달을 사용한다. helper의 이름에 SSM이 남아 있지만 현재 배포 workflow는 self-hosted runner에서 기존 helper를 실행한다. MCP 변수는 설정하지 않으면 OFF이며, 두 flag 불일치·ON 필수값 누락·환경변수 줄바꿈은 컨테이너 변경 전에 거부한다. 키의 암호학적 유효성과 issuer/resource 계약은 애플리케이션 시작 검증도 통과해야 한다.

### DNS·TLS·프록시 선행 작업

1. DNS CNAME 호스트 `mcp`, 대상 `api.bukae.co.kr.`을 등록한다. 가비아 입력란은 대상 마지막 점을 요구한다. TTL은 초기 300초 또는 제공되는 600초를 사용할 수 있다.
2. 기존 서버의 Nginx에 `mcp.bukae.co.kr` hostname과 해당 이름을 포함하는 유효한 HTTPS 인증서를 준비한다. DNS 연결만으로 기존 `api.bukae.co.kr` 인증서가 새 hostname을 보장하지 않는다. 현재 운영 vhost·인증서 갱신 방식 확인 후 적용하며, 기존 API vhost를 덮어쓰지 않는다.
3. `/mcp`, `/.well-known/oauth-protected-resource/mcp`, `/.well-known/oauth-authorization-server`, `/oauth2/*`, `/mcp-auth/*`, `/login/oauth2/code/google`이 같은 백엔드에 도달해야 한다. `Host`, HTTPS scheme·원격 주소는 신뢰하는 프록시가 설정하고 클라이언트가 임의 지정한 전달 헤더를 그대로 신뢰하지 않는다. MCP 응답의 proxy buffering/cache를 끄고 실제 응답 시간을 수용하는 timeout을 확인한다.
4. Google OAuth client의 승인 redirect URI에 `https://mcp.bukae.co.kr/login/oauth2/code/google`을 **추가**하고 기존 URI를 유지한다. backend `OAUTH_REDIRECT_URIS`는 별도의 로그인 후 frontend 목적지 allowlist이므로 이 Google 등록을 대체하지 않는다.
5. 기존 쿠키는 host-only다. `api.bukae.co.kr`에서 로그인한 쿠키가 MCP hostname으로 공유된다고 가정하지 않는다. 최초 MCP 연결에서는 Google 로그인이 다시 필요할 수 있고, Google 세션 재사용과 부캐 쿠키 재사용은 별도로 검증한다. 이를 위해 쿠키 Domain을 확장하지 않는다.

운영자 확인·배포는 승인된 CI/CD·관리 경로를 이용한다. 과거 M3에서 받은 SSH 허용은 이후 작업의 권한이 아니다. 현재 프로젝트 규칙에 따라 SSH 기반 작업은 수행하지 않는다. 새 호스트 설정 확인 전 MCP를 ON으로 활성화하지 않는다.

서버에서 Nginx 1.24·Certbot nginx installer 및 `/etc/nginx/sites-enabled/` 구조를 확인했다. [MCP bootstrap vhost](../../ops/nginx/mcp.bukae.co.kr.conf)는 기존 API 컨테이너의 `127.0.0.1:8080`으로 연결한다. 별도 site로 설치하고 `nginx -t` 후 reload한 다음, 기존 Certbot 계정으로 `certbot --nginx --non-interactive --redirect --cert-name mcp.bukae.co.kr -d mcp.bukae.co.kr`을 실행하는 적용안이다. Certbot이 생성하는 TLS·HTTP redirect/갱신 설정은 서버에 보관한다. bootstrap 파일 자체는 HTTP 설정이므로 **인증서 발급·HTTPS 검증 전 사용 안내와 MCP 활성화를 하지 않는다.** 기존 site가 있으면 덮어쓰지 말고 먼저 대조한다. 실패 시 새 site를 비활성화하고 Nginx 검증 후 reload하며, 기존 API site와 인증서는 유지한다.

### 개인 무료 계정 기준 검증 범위

2026-10-24 공식 문서 확인 기준이다. 플랫폼의 지원 안내와 부캐 서버의 실제 연결 성공은 다른 증거다.

| 앱 | 확인된 안내 | M3 검증 |
| --- | --- | --- |
| Claude Free | 원격 커스텀 연결 1개 지원, 자체 OAuth client 입력 지원 | 무료 계정의 우선 검증 대상; 실제 연결 전 |
| ChatGPT Free | 현재 공식 안내에서 커스텀 MCP 지원 확인 안 됨 | 무료 지원으로 표시하지 않음 |
| ChatGPT Pro | read/fetch 권한의 커스텀 MCP 연결 안내 | 보유 계정으로 조회·갱신 호환성 별도 확인; Free 증거로 사용하지 않음 |
| Gemini 개인 계정 | 미국·18세 이상·영어·활동 설정 등 조건 명시; Free/Plus 지원 구분 미확인 | 국내 무료 연결 지원을 보장하지 않음; 현재 계정 UI 자격 확인 필요 |

출처: [Claude 커스텀 연결](https://support.claude.com/en/articles/11175166-get-started-with-custom-connectors-using-remote-mcp), [Claude OAuth](https://claude.com/docs/connectors/building/authentication), [ChatGPT 커스텀 MCP](https://help.openai.com/en/articles/12584461-connecting-custom-mcp-servers-in-chatgpt), [OpenAI OAuth](https://developers.openai.com/plugins/build/auth), [Gemini 커스텀 앱](https://support.google.com/gemini/answer/17209137?hl=en).

위 표는 M3 당시 조사 기록이다. 후속 DCR 구현의 대상은 ChatGPT·Claude이며, 아래 URL-only 경로의 실제 앱 검증을 통과하기 전에는 지원 완료로 표시하지 않는다. 과거 수동 Claude 연결 성공도 DCR 성공의 증거로 사용하지 않는다. 계정 요금제·커스텀 연결 지원 조건은 앱별 검증 시 다시 확인한다.

Claude의 공식 hosted callback은 `https://claude.ai/api/mcp/auth_callback`이다. ChatGPT는 현재 연결 관리 화면이 제시하는 정확한 callback URI를 확인해 등록한다. 앱의 OAuth client 값·인증 방식·callback은 provisioning과 일치해야 한다. 각 앱에서 최초 동의·거부·조회 4종·access 만료 후 refresh·연결 해제·서버 재시작 후 재연결을 확인한다. `offline_access`는 OIDC의 갱신 요청 관례이지 모든 OAuth 서버의 필수 scope로 간주하지 않는다. 현재 `reference:read`에서 발급되는 회전 refresh가 실제 앱에서 동작하는지 검증한다.

## URL-only DCR 연결

사용자는 원격 주소 `https://mcp.bukae.co.kr/mcp`를 입력하고 부캐 로그인·조회 권한 동의를 진행한다. Claude의 OAuth client 선택은 ‘자동으로 등록’이다. Client ID·secret은 클라이언트 앱이 자동 등록·보관하며 사용자에게 복사하도록 요구하지 않는다. CIMD·`private_key_jwt`는 이번 범위에 포함하지 않는다. 새 분석·새 인사이트 생성(M4/M5)은 계속 보류한다.

- `MCP_AUTH_ENABLED=true` 및 `MCP_DCR_ENABLED=true`일 때 `POST /oauth2/register`를 제공하고 AS metadata에 `registration_endpoint`를 광고한다. OFF에서는 해당 경로가 404다. 신규 등록에 initial access token이나 사용자 세션을 요구하지 않으며, 등록 자체는 사용자 데이터 권한·연결·grant를 만들지 않는다.
- JSON `redirect_uris`는 1–4개, 이번 대상은 정확한 `https://chatgpt.com/connector_platform_oauth_redirect` 또는 `https://claude.ai/api/mcp/auth_callback`이다. 서로 다른 앱 callback 혼합·wildcard·query·fragment·다른 host는 거부한다. 실제 앱이 다른 주소를 요구하면 공식 근거와 연결 증거를 확인한 후 좁게 추가한다.
- `token_endpoint_auth_method`는 명시적 `none`, `client_secret_basic`, `client_secret_post`를 지원한다. 생략 시 RFC7591 기본값 `client_secret_basic`이다. secret 방식은 최초 201 응답으로만 raw secret을 전달하고 해시를 저장한다. public `none`은 client 식별일 뿐 비밀 인증이 아니며 PKCE S256·code/client/resource 결합·사용자 동의가 필요하다.
- `grant_types` 생략 시 `authorization_code`; 명시된 `refresh_token`만 추가한다. `response_types`는 `code`, scope는 `reference:read`다. 요청하지 않은 refresh 권한을 확대하지 않는다. 성공 응답에 실제 등록 설정을 반환하며 등록 관리용 token·수정/삭제 API는 발급하지 않는다.
- 앱 이름은 신뢰 증명이 아니다. callback에 따라 통제된 표시명을 사용하고 외부 계정 이메일을 알거나 검증했다고 표시하지 않는다. 알 수 없는 확장 필드는 권한에 반영하지 않고 무시하며 URL·logo·JWKS를 가져오지 않는다.
- public refresh 발급·client 식별만 SAS 확장으로 처리한다. 기존 code PKCE, grant 잠금, refresh 회전·재사용 탐지·철회 정책을 재사용한다. 기존 수동 secret client도 계속 지원하며, 공통 `McpClientPolicy`를 수동 발급·DCR·부팅 검증에서 사용한다.
- refresh 없는 code-only 등록도 지원한다. 미교환 code의 연결은 5분 만료를 유지하고, 성공한 교환 후에는 발급된 access token의 10분 만료까지 연결이 유효하다. 그 이후 자동 갱신 없이 재인증해야 하므로 7일 갱신 정책은 refresh를 요청한 등록에만 적용한다.

등록 속도 제한은 **프로세스별**이다. IP는 신뢰 프록시에서 정규화한 Servlet 원격 주소만 사용하며, 요청의 임의 `X-Forwarded-For`를 직접 읽지 않는다. IP 캐시는 최대 1,000개다. 등록 DB 상한은 PostgreSQL transaction advisory lock 아래 count+save하여 여러 프로세스에서도 보장한다. DB 작업은 transaction 10초·lock 3초·statement 8초로 제한한다. 한도 초과는 429·`Retry-After`, 저장소 일시 실패는 안전한 503·`Retry-After`다. 응답은 `no-store`다.

총량 포화는 `MCP_DCR_CAPACITY_REACHED` WARN과 등록 429로 관측한다. 운영 로그 경보에서 이 marker를 감시하도록 설정 확인이 필요하다. 이번 변경은 외부 알림 채널을 새로 만들지 않는다. 포화 상태에서는 신규 등록만 거부하고 기존 사용자 연결을 삭제하지 않는다. 각 자동 등록은 새로운 client ID이며 이름/callback이 같다고 병합하지 않는다. 등록 client에는 임의의 7일/30일 만료나 자동 삭제를 넣지 않으며, 기존 만료 grant 정리와 구분한다.

### 배포·검증·복구 순서

1. 기존 테이블을 재사용한다. 이번 DCR에 추가 SQL migration은 없다. DCR public/secret과 기존 client를 읽는 호환 버전을 먼저 DCR OFF로 배포한다. 신규 변수를 GitHub Variables → 배포 helper → 컨테이너로 전달했는지 확인한다.
2. 승인 후 DCR을 켜고 두 앱 각각 ID/Secret을 비운 자동 등록 → 로그인·동의 → 4종 조회 → access 만료 후 refresh → 해제 후 차단 → 재연결을 검증한다. 앱의 실제 payload/auth method/callback과 계정 조건도 확인하되 secret/token은 기록하지 않는다. 현재 로컬·PostgreSQL 검증은 이 실앱 검증을 대체하지 않는다.
3. 검증 후 frontend `NEXT_PUBLIC_MCP_ENABLED=true`로 빌드·배포한다. 백엔드 등록 설정과 프런트 노출 설정은 별개다. 실제 성공한 배포와 운영 화면까지 확인한다.
4. 신규 등록만 중지하려면 `MCP_DCR_ENABLED=false`로 변경한다. 이미 등록된 public/secret client의 갱신·철회는 유지된다. 등록이 0개인 부팅은 DCR ON일 때만 허용하므로, 빈 registry의 DCR을 끌 때는 MCP 인증·전송도 함께 OFF로 준비한다.
5. DCR 행이 생긴 뒤 secret-only 구버전 이미지로 되돌리면 부팅 검증에 실패할 수 있다. 복구 기준은 DCR 데이터 호환 버전이며 기존 client/grant를 일괄 삭제하지 않는다. 전체 MCP 중지는 아래 절차를 따른다.

## 운영자 전용 provisioning

`api-server`에서 다음 task를 명시적으로 실행한다. 일반 build/test/애플리케이션 시작에서는 실행되지 않는다.

```sh
./gradlew --no-daemon mcpProvision -Poperation=keys
./gradlew --no-daemon mcpProvision -Poperation=client
```

Gradle이 없는 배포 이미지에서는 같은 operator를 bootJar 내부 classpath로 실행할 수 있다. 아래 entrypoint의 로딩은 로컬 배포 jar로 확인했으며, 실제 `keys`/`client` 실행은 승인된 운영 단계에서만 수행한다.

```sh
java -Dloader.main=com.java.bukae.security.mcp.McpClientProvisioner \
  -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher keys
# 같은 entrypoint의 마지막 인자를 client로 바꾸면 아래 provisioning 환경 변수 사용
```

`keys`는 키를 생성해 출력하며 DB에 접근하지 않는다. 출력은 비밀 저장소로 옮기고 일반 CI 로그에 남기지 않는다. `client`는 아래 환경 변수로 지정한 DB에 **새 client를 저장**하고 client ID와 최초 secret을 출력한다. 실제 운영 DB 실행에는 별도 승인이 필요하다.

- `MCP_PROVISION_CLIENT_NAME`: 사용자에게 표시할 앱 이름
- `MCP_PROVISION_REDIRECT_URI`: 정확히 등록할 HTTPS callback
- `MCP_PROVISION_AUTH_METHOD`: `client_secret_basic` 또는 `client_secret_post`
- `MCP_PROVISION_JDBC_URL`, `MCP_PROVISION_DB_USER`, `MCP_PROVISION_DB_PASSWORD`: 대상 DB 접속 정보

지원 grant는 authorization code와 refresh뿐이다. PKCE S256과 동의가 필수이며, 기본 scope는 `reference:read`이며, 생성 권한을 허용한 client는 `reference:read reference:create`를 요청할 수 있다. Code는 5분, access token은 10분, refresh token은 발급·교체 시점부터 7일이다. refresh는 매번 회전하며 연결의 유효기간도 현재 refresh 만료 시각에 맞춰 갱신한다. 최초 연결일부터 계산하는 별도의 최대 수명은 없다. 7일간 토큰 갱신이 없으면 재인증이 필요하다. 외부 앱의 자동 갱신도 포함하므로 사용자 활동을 추적하는 정책과는 다르다.

미배포 M1의 이전 30일 설정으로 만든 개발용 client는 새 7일 정책으로 다시 준비해야 한다. 시작 시 등록 client의 token 설정을 검증하며 기존 client를 묵시적으로 수정하지 않는다. 운영 DB provisioning은 별도 승인 절차를 따른다.

authorize·code 교환·refresh 요청에는 모두 설정된 `/mcp` URI와 같은 `resource`를 하나씩 전송해야 한다. scope를 새로 늘리려면 사용자 동의가 필요하다. 허용 집합은 `reference:read` 또는 `reference:read reference:create`이며 create 단독 요청은 거부한다.

## M3 호출 제한과 검증 경계

- 인증 앞단: 전용 MCP·OAuth endpoint는 Spring Security보다 앞선 필터에서 IP별 token bucket을 적용한다. 기존 `APP_RATE_LIMIT_CAPACITY`·`APP_RATE_LIMIT_REFILL_TOKENS_PER_SECOND` 설정을 재사용하며 기본 burst 20, 초당 20토큰 보충이다. 기존 웹 경로의 필터 순서와 정책은 바꾸지 않는다. 공용 Google 로그인 진입/콜백에는 기존 웹 필터가 적용된다.
- 조회: 동일 사용자의 연결·앱·4개 도구는 하나의 bucket을 공유한다. burst 60, 분당 60토큰 보충이며 모든 사용자 합산 최대 4개 서비스 callback을 동시에 실행한다. 한도 초과는 대기열에 넣지 않고 재시도 가능한 오류로 반환한다. 실제 동기 조회 callback이 끝나거나 예외가 나면 permit을 돌려준다.
- HTTP 한도 오류는 429·`Retry-After`, 도구 한도 오류는 `isError=true`와 `retryable=true`다. 인증·scope·입력 검증은 조회 실행 한도보다 먼저 수행한다.
- 한도는 **프로세스별**이며 분산 quota가 아니다. IP·사용자 bucket은 각각 최대 1,000개만 캐시하고 오래된 항목을 만료한다. 많은 식별자로 캐시가 교체되면 과거 bucket 상태가 유지되지 않을 수 있다. 인스턴스를 늘리거나 운영 관측에서 한계가 확인되면 그때 공유 제한을 검토한다.
- 로컬 실제 Servlet 테스트는 인증 저장소 호출 전에 IP 제한이 작동함을 검증하고, callback 동시성 테스트는 다섯 번째 호출 거부와 성공·예외 후 permit 반환을 확인한다. 이 증거는 운영 DB 지연·실제 AI 앱의 호출 패턴·기존 웹 조회 성능을 보장하지 않는다. 제한 배포 후 소규모 부하 관측과 앱별 연결 검증을 별도로 완료한다.

## 연결 관리 화면

frontend 빌드 시 `NEXT_PUBLIC_MCP_ENABLED=true`를 설정해야 설정 창의 ‘연결된 앱’이 노출된다. 기본값은 OFF다. BFF에는 `MCP_APP_ORIGIN`을 frontend의 정확한 origin으로 설정한다. 이 값이 없거나 Origin·CSRF 검증이 실패하면 연결 해제를 거부한다.

연결 관리 API는 기존 웹 인증을 사용한다.

- `GET /api/v1/me/mcp-connections`: 자신의 활성 연결 목록
- `DELETE /api/v1/me/mcp-connections/{id}`: 자신의 연결 해제. 이미 해제한 자신의 연결도 204; 타인/존재하지 않는 ID는 동일한 404

MCP token은 기존 웹 API나 연결 관리 API의 로그인 수단이 아니다. 웹 JWT·쿠키도 `/mcp`의 인증 수단이 아니다.

## 철회와 중지

기획 조회만 중지하려면 `MCP_IDEATION_READ_ENABLED=false`로 배포한다. `tools/list`에서 두 기획 도구가 빠지며 이전 목록을 캐시한 클라이언트의 직접 호출도 unknown tool 오류로 거부한다. 분석 조회 2종·기존 웹 HTTP 기획 기능·저장 데이터·OAuth 연결은 유지한다. `true`로 다시 배포하면 기존 기획 조회 2종이 복구된다. 앱 연결 검증은 현재 2종을 기준으로 하며 아래 과거 M3/DCR의 4종 검증 기록은 복구 시 추가 검증 범위다.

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


## M4 생성 권한 재동의

배포 전에 `ops/database/2026-11-02-reference-admission-fingerprint.sql`을 승인된 DB 변경 절차로 적용한다. 생성 flag가 OFF여도 새 바이너리는 이 열을 읽으므로 DB가 먼저 준비되어야 한다. 기존 NULL 행은 과거 재시도 정책을 유지하며 수정 가능한 제목·메모에서 fingerprint를 역산해 채우지 않는다.

`MCP_REFERENCE_CREATE_ENABLED=true` 공개 시 신규 DCR의 scope 생략 기본값과 OAuth/resource 메타데이터는 read+create를 제공한다. 명시한 read 요청은 그대로 유지한다. 등록 scope는 앱이 요청할 수 있는 상한이며 사용자 승인이나 token grant가 아니다. 동의 화면과 발급 token은 실제 요청·승인한 scope만 반영한다.

기존 public/confidential client의 허용 scope 확장은 운영자의 명시 선택으로만 실행한다. 별도 운영 승인 후 public `client_id` 목록을 확정하고 `ops/database/2026-11-02-mcp-reference-create-clients.sql`을 `psql -v ON_ERROR_STOP=1 -v client_ids='["approved-client-id"]' -f ...`로 적용한다. 같은 목록으로 반복 실행해도 이미 확장된 행은 변하지 않는다. 빈 목록은 아무 행도 변경하지 않는다. 적용 전후 각 선택 client의 `scopes`를 조회해 read+create 여부를 확인한다. 이 작업은 기존 ID·secret·grant 설정과 사용자 consent·authorization·connection·token을 수정하지 않는다.

그 뒤 ChatGPT에서 새 scope를 요청하는 재동의/재연결을 수행한다. 기존 client ID/secret을 다시 발급하거나 사용자에게 입력시키지 않는다. read-only token은 client capability 확장 후에도 생성할 수 없고, refresh 요청으로 권한을 늘릴 수 없다. read+create 승인 후 새 token에 두 scope가 들어있는지 실제 앱에서 확인해야 한다. 로컬 OAuth 통합 테스트는 실제 ChatGPT의 재연결 UX를 보장하지 않는다.

생성 공개 중단은 `MCP_REFERENCE_CREATE_ENABLED=false`로 배포한다. 생성 도구가 제거되지만 기존 read+create token의 읽기·refresh·철회는 유지한다. 기존 capability/grant를 되돌리거나 create를 모르는 구버전 바이너리로 단순 rollback하지 않는다.

## 웹·MCP 공통 분석 기획 지침

기획 지침의 단일 원본은 `api-server/src/main/resources/prompts/reference-analysis-planning-guide.v1.md`다. 웹은 `GET /api/v1/reference-analyses/{analysisId}/planning-guide`의 `version`·`instructions`에 기존 분석 JSON을 붙여 복사용 프롬프트를 만든다. MCP의 `get_reference_planning_guide`는 같은 본문을 반환하고, 분석 자료는 기존 `get_reference_analysis`로 조회하도록 안내한다. 새 기획을 서버에서 생성하거나 저장하지 않으며 PDF도 제공하지 않는다.

두 경로 모두 기존 분석 소유권·완료/지원 형식·프롬프트 이용 권한을 확인한다. MCP는 기존 `reference:read`와 조회 제한을 사용하므로 추가 OAuth 권한 동의는 필요 없다. 지침 조회 자체는 artifact 사용 기록을 만들지 않으며, 웹에서 실제 복사할 때의 기존 사용 기록은 유지한다. MCP 응답 예산을 초과하면 지침을 잘라 반환하지 않고 오류를 반환한다.

배포는 backend endpoint/도구를 먼저 제공하고 frontend를 뒤에 배포한다. 새 웹은 로컬 기획 지침 사본으로 대체하지 않으므로 endpoint가 없거나 조회에 실패하면 재시도 안내를 표시한다. MCP 도구 목록을 갱신하면 새 도구가 반영된다. `create_reference_analysis`는 특정 명령어 대신 지원 영상 URL과 새 분석 의도를 기준으로 선택하도록 안내하며, 명시적 기존 결과 조회·분석 금지 요청에는 생성하지 않는다.
