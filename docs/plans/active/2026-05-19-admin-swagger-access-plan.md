# 2026-05-19 Admin Swagger Access Plan

## Status

Active. Implementation is deployed and unauthenticated production protection was
verified. Admin and non-admin production access verification remains.

Production verification note, 2026-05-20:

- `GET https://api.bukae.co.kr/admin/swagger` returned `401` without credentials.
- `GET https://api.bukae.co.kr/v3/api-docs` returned `401` without credentials.
- `GET https://api.bukae.co.kr/swagger-ui/index.html` returned `401` without credentials.
- Responses included no-store/no-cache headers.

Remaining closure item:

- Verify `admin` session can load `/admin/swagger`, `/swagger-ui/index.html`, and `/v3/api-docs`.
- Verify authenticated non-admin session receives `403`.

## Problem

Before this admin Swagger change, production returned `404` for:

- `https://api.bukae.co.kr/v3/api-docs`
- `https://api.bukae.co.kr/swagger-ui/index.html`

That behavior was intentional because the production profile disabled springdoc:

```properties
springdoc.api-docs.enabled=false
springdoc.swagger-ui.enabled=false
```

The team now wants a production-accessible API contract page, but only Bukae
admin users should be able to view it.

## Current State

### Springdoc Dependency Exists

`api-server/build.gradle` includes:

```gradle
implementation 'org.springdoc:springdoc-openapi-starter-webmvc-ui:2.8.14'
```

### Local Profile Enables Swagger

`application-local.properties`:

```properties
springdoc.api-docs.enabled=true
springdoc.swagger-ui.enabled=true
```

### Production Profile Disables Swagger

`application-prod.properties`:

```properties
springdoc.api-docs.enabled=false
springdoc.swagger-ui.enabled=false
```

### SecurityConfig Currently Has a Dangerous Future Footgun

`SecurityConfig` currently permits Swagger paths:

```java
.requestMatchers("/swagger-ui/**", "/v3/api-docs/**").permitAll()
```

This is safe only because production disables springdoc. If production enables
springdoc without changing this rule, OpenAPI JSON and Swagger UI become public.

### Existing Admin Page Pattern

The monitoring page already solves a similar browser UX problem:

- Path: `/admin/monitoring`
- Browser sends `refresh_token` HttpOnly cookie automatically.
- Controller extracts `refresh_token`.
- `AdminMonitoringPageAccessService` checks active refresh session and `Role.ADMIN`.
- Unauthenticated users get `401`.
- Authenticated non-admin users get `403`.

This is the right identity source for a browser-opened admin page.

## Decision

Use an admin-protected Swagger portal, but do not rely on a pure Bearer token
flow for the initial Swagger UI page load.

Recommended implementation:

1. Enable springdoc in production only behind an explicit feature flag.
2. Remove `permitAll()` from native Swagger paths.
3. Protect Swagger UI and OpenAPI JSON with a custom Spring Security
   authorization manager that validates the existing `refresh_token` cookie and
   requires `Role.ADMIN`.
4. Add `/admin/swagger` as the human-facing entry point.
5. Keep direct native paths protected as well, so bypassing `/admin/swagger`
   does not expose anything.

This is a hybrid of option 3:

- The user-facing entry is an internal admin page/path.
- The actual Swagger resources are still served by springdoc.
- Security is enforced in Spring Security before springdoc handlers run.

## Why This Is Better Than Plain `hasRole("ADMIN")`

Plain role-based matcher:

```java
.requestMatchers("/swagger-ui/**", "/v3/api-docs/**").hasRole("ADMIN")
```

works well for API clients that send:

```http
Authorization: Bearer <access-token>
```

It is not enough for a browser-opened Swagger page because the first request to:

```text
/swagger-ui/index.html
```

does not automatically include an `Authorization` header. The browser does,
however, automatically include same-domain cookies. Since Bukae already stores
the refresh token in an HttpOnly cookie, a cookie-backed admin check gives the
team the desired "open it like a page" experience.

## Tradeoff Analysis

### Option A: Keep Swagger Disabled in Production

Description:

- Current behavior.
- Local Swagger only.

Pros:

- Strongest security posture.
- No accidental production API contract exposure.
- No production docs endpoint to scan.

Cons:

- Team cannot inspect production contract from one URL.
- Frontend/API coordination depends on local runs or generated docs.
- Harder for non-backend teammates to verify current deployed contract.

Verdict:

- Good default.
- Does not satisfy the team admin-page requirement.

### Option B: Enable Swagger and Protect With Bearer `hasRole("ADMIN")`

Description:

- Enable springdoc in prod.
- Change Swagger matchers to `.hasRole("ADMIN")`.

Pros:

- Simple Spring Security model.
- Uses access token role claims.
- Works with curl/Postman.

Cons:

- Poor browser UX for initial HTML load.
- Swagger UI static page cannot attach `Authorization` before it has loaded.
- Team would need manual headers, browser extensions, or a separate login flow.
- Easy to misinterpret as "broken" when direct browser access returns `401`.

Verdict:

- Technically secure.
- Operationally awkward for the requested use case.

### Option C: Enable Swagger Publicly and Require Token Only for API Calls

Description:

- Swagger UI and `/v3/api-docs` are public.
- Actual API calls still require JWT.

Pros:

- Very easy.
- Swagger UI loads for everyone.

Cons:

- Leaks endpoint inventory, DTO names, request fields, error schemas, and
  internal API shape.
- Increases reconnaissance value for attackers.
- Contradicts "admin users only."

Verdict:

- Not acceptable for this service.

### Option D: Basic Auth Around Swagger

Description:

- Protect Swagger paths with nginx or Spring Basic Auth.
- Separate username/password.

Pros:

- Common in small internal tools.
- Browser-native prompt works.
- Does not need frontend work.
- Can be implemented at nginx quickly.

Cons:

- Separate credential lifecycle.
- Not tied to Bukae user table or `Role.ADMIN`.
- Password sharing is likely.
- Revoking an individual teammate requires rotating shared credentials unless
  per-user Basic Auth is built.

Verdict:

- Good emergency fallback.
- Not the best fit because Bukae already has admin identity.

### Option E: Separate Subdomain or VPN-Only Docs

Description:

- `docs.bukae.co.kr` or private network route for Swagger.

Pros:

- Clean separation from public API domain.
- Can add nginx auth, IP allowlist, mTLS, or VPN.

Cons:

- Requires DNS, certificate, nginx, and operations overhead.
- User explicitly wanted to avoid extra DNS work in the prior monitoring flow.
- Still needs an identity layer if the requirement is "Bukae ADMIN only."

Verdict:

- Good future hardening.
- Too heavy for the current requirement.

### Option F: Admin Swagger Portal With Refresh Cookie + ADMIN Role

Description:

- Add `/admin/swagger`.
- Browser sends existing HttpOnly `refresh_token` cookie.
- Security or controller checks active refresh session and `Role.ADMIN`.
- Native springdoc paths are protected by the same admin-cookie rule.

Pros:

- Best UX for team members.
- Reuses existing login/session model.
- Role changes in DB take effect without separate credential rotation.
- No new DNS.
- No frontend app modification required.
- Can keep prod Swagger behind a feature flag.

Cons:

- Slightly more code than Basic Auth.
- Swagger static asset/API docs requests may perform DB reads for admin checks.
- Needs careful matcher order so static resource permits do not accidentally
  bypass Swagger protection.
- Requires tests because a mistaken `permitAll()` would expose the docs.

Verdict:

- Best fit for the current architecture and requirement.

## Recommended Architecture

```text
Browser
  |
  | GET /admin/swagger
  | Cookie: refresh_token=<HttpOnly>
  v
Nginx api.bukae.co.kr
  |
  v
Spring Security
  |
  | AdminSwaggerAuthorizationManager
  | - read refresh_token cookie
  | - find active refresh session
  | - load user
  | - require ACTIVE + Role.ADMIN
  v
Spring MVC / springdoc
  |
  | /admin/swagger redirects or forwards to Swagger UI
  | /swagger-ui/** served by springdoc
  | /v3/api-docs/** served by springdoc
```

## Target Routes

Human entry:

```text
GET /admin/swagger
```

Protected springdoc routes:

```text
GET /swagger-ui.html
GET /swagger-ui/**
GET /v3/api-docs
GET /v3/api-docs/**
```

Optional later cleanup:

```text
GET /admin/swagger/ui
GET /admin/swagger/api-docs
```

The first implementation should prioritize a robust protected deployment over
path aesthetics. After the default paths are protected, we can decide whether to
relocate springdoc under `/admin/swagger/**`.

## Configuration Plan

### Production Feature Flag

Add production properties:

```properties
app.admin.swagger.enabled=${APP_ADMIN_SWAGGER_ENABLED:false}
springdoc.api-docs.enabled=${APP_ADMIN_SWAGGER_ENABLED:false}
springdoc.swagger-ui.enabled=${APP_ADMIN_SWAGGER_ENABLED:false}
```

Reason:

- Default production remains closed.
- Enabling Swagger requires an explicit GitHub secret/env change.
- Rollback is one env flag.

### Local Profile

Keep local Swagger enabled:

```properties
springdoc.api-docs.enabled=true
springdoc.swagger-ui.enabled=true
```

Local can remain permissive because it is developer-only.

### Optional UI Behavior

Consider disabling production "Try it out" by default:

```properties
springdoc.swagger-ui.supportedSubmitMethods=
```

Reason:

- Admin docs should primarily be a contract viewer.
- Mutating production APIs from Swagger UI is risky.
- If the team needs Try-it-out, enable it later behind another explicit flag.

This needs local verification because springdoc property binding for empty list
behavior should be confirmed against the current dependency version.

## Security Implementation Plan

### 1. Extract Admin Page Access Service Into Reusable Admin Access Service

Current class:

```text
AdminMonitoringPageAccessService
```

Recommended refactor:

```text
AdminPageAccessService
```

or:

```text
AdminCookieAccessService
```

Responsibilities:

- Read or accept raw refresh token.
- Call `RefreshSessionService.findActiveUserId(rawRefreshToken)`.
- Load user from `UserRepository`.
- Require `UserStatus.ACTIVE`.
- Require `Role.ADMIN`.
- Return a small access result:

```java
record AdminCookieAccess(boolean authenticated, boolean admin) {}
```

Reason:

- Monitoring and Swagger should not duplicate admin-cookie logic.
- The name should not be monitoring-specific once Swagger uses it.

### 2. Add `AdminSwaggerAuthorizationManager`

Purpose:

- Apply admin refresh-cookie authorization inside `SecurityFilterChain`.
- Protect springdoc handlers before they execute.

Behavior:

- Missing/invalid refresh cookie -> deny as unauthenticated.
- Active non-admin user -> deny as forbidden.
- Active admin user -> grant.

Implementation detail:

- It can implement `AuthorizationManager<RequestAuthorizationContext>`.
- It should read `refresh_token` from the request cookie.
- It should delegate to the reusable admin access service.

Important:

- This check must not rotate refresh tokens.
- It must use the read-only `findActiveUserId()` path.
- It should not allow query-string tokens.

### 3. Update `SecurityConfig`

Replace:

```java
.requestMatchers("/swagger-ui/**", "/v3/api-docs/**").permitAll()
```

with a protected rule:

```java
.requestMatchers(
        "/admin/swagger",
        "/admin/swagger/**",
        "/swagger-ui.html",
        "/swagger-ui/**",
        "/v3/api-docs",
        "/v3/api-docs/**")
.access(adminSwaggerAuthorizationManager)
```

Order requirement:

- This rule must appear before any broad static-resource permit rule if that
  rule matches Swagger assets.
- Verify with security tests.

### 4. Add `/admin/swagger` Entry Controller

Add a small controller:

```text
AdminSwaggerController
```

Candidate behavior:

```http
GET /admin/swagger -> 302 /swagger-ui/index.html
```

or:

```http
GET /admin/swagger -> 200 small HTML with link to /swagger-ui/index.html
```

Recommended first version:

- Redirect to `/swagger-ui/index.html`.
- Security manager protects both `/admin/swagger` and the final `/swagger-ui/**`
  route.

Reason:

- Minimal custom HTML.
- Less maintenance.
- springdoc remains responsible for Swagger UI internals.

### 5. Add No-Store Headers For Docs Paths

Apply no-store cache headers to:

```text
/admin/swagger
/swagger-ui.html
/swagger-ui/**
/v3/api-docs/**
```

Reason:

- API docs can expose internal contract details.
- Browser/proxy caching should be minimized for admin-only pages.

Implementation options:

- Security headers config for these paths.
- Small filter with `OncePerRequestFilter`.
- Controller-level no-store only covers `/admin/swagger`, not native springdoc
  handlers, so a filter is more complete.

## OpenAPI Surface Review

Before enabling in production, audit the generated OpenAPI paths.

Risk areas:

- Internal ingestion endpoints:
  - `/api/internal/project-runtime/**`
  - `/api/internal/observability/**`
- Admin endpoints:
  - `/api/v1/admin/**`
- OAuth callback details.
- DTO fields containing implementation details.
- Error response examples that expose sensitive operational fields.

Action:

- Run local `/v3/api-docs`.
- Review path list.
- Hide internal endpoints with `@Hidden` or `springdoc.paths-to-exclude` if they
  do not need to appear in admin Swagger.

Recommended production exclusion candidates:

```properties
springdoc.paths-to-exclude=/api/internal/**,/actuator/**
```

Admin APIs may remain visible because only admins can view the docs.

## Operational Plan

### Phase 0: Baseline Confirmation

Confirm current behavior:

```bash
curl -i https://api.bukae.co.kr/v3/api-docs
curl -i https://api.bukae.co.kr/swagger-ui/index.html
```

Expected:

```text
404
```

### Phase 1: Implement Security Foundation

Tasks:

- Rename or generalize `AdminMonitoringPageAccessService`.
- Add `AdminSwaggerAuthorizationManager`.
- Wire it into `SecurityConfig`.
- Add `/admin/swagger` redirect controller.
- Add no-store filter or headers.
- Keep production springdoc disabled by default.

Expected result:

- Local/test profile can prove authorization rules.
- Production behavior remains unchanged until env flag is set.

### Phase 2: Enable Springdoc Behind Flag

Tasks:

- Add:

```properties
app.admin.swagger.enabled=${APP_ADMIN_SWAGGER_ENABLED:false}
springdoc.api-docs.enabled=${APP_ADMIN_SWAGGER_ENABLED:false}
springdoc.swagger-ui.enabled=${APP_ADMIN_SWAGGER_ENABLED:false}
```

- Add deployment secret/env:

```text
APP_ADMIN_SWAGGER_ENABLED=true
```

Expected result:

- Without the flag, prod returns 404.
- With the flag, prod exposes docs only to admin-cookie requests.

### Phase 3: Local Verification

Run:

```bash
cd api-server
./gradlew test
```

Add specific tests:

- `/admin/swagger` without cookie -> `401`
- `/admin/swagger` non-admin cookie -> `403`
- `/admin/swagger` admin cookie -> `302` or `200`
- `/swagger-ui/index.html` without cookie -> `401`
- `/swagger-ui/index.html` non-admin cookie -> `403`
- `/v3/api-docs` without cookie -> `401`
- `/v3/api-docs` non-admin cookie -> `403`
- `/v3/api-docs` admin cookie -> `200`
- Production-disabled profile -> `/v3/api-docs` returns `404`

### Phase 4: Deploy Closed

Deploy code with:

```text
APP_ADMIN_SWAGGER_ENABLED=false
```

Verify:

```bash
curl -s -o /dev/null -w '%{http_code}' https://api.bukae.co.kr/v3/api-docs
curl -s -o /dev/null -w '%{http_code}' https://api.bukae.co.kr/swagger-ui/index.html
```

Expected:

```text
404
404
```

Reason:

- Confirms the code deploy did not accidentally open Swagger.

### Phase 5: Enable For Admins

Set GitHub secret/env:

```text
APP_ADMIN_SWAGGER_ENABLED=true
```

Redeploy API server.

Verify anonymous:

```bash
curl -i https://api.bukae.co.kr/admin/swagger
curl -i https://api.bukae.co.kr/v3/api-docs
```

Expected:

```text
401
401
```

Verify logged-in admin browser:

```text
https://api.bukae.co.kr/admin/swagger
```

Expected:

- Swagger UI loads.
- `/v3/api-docs` loads.
- Browser network tab shows `200` for docs JSON.

Verify non-admin:

- Login as non-admin.
- Open `/admin/swagger`.
- Expected `403`.

### Phase 6: Monitoring and Audit

Add logs:

- Admin Swagger access allowed:
  - user id
  - path
  - trace id
- Denied access:
  - authenticated vs non-admin
  - path
  - trace id

Do not log:

- raw refresh token
- access token
- cookies

Optional metrics:

- `bukae_admin_swagger_access_total{result="allowed|unauthenticated|forbidden"}`

## Acceptance Criteria

Security:

- Production Swagger is closed unless `APP_ADMIN_SWAGGER_ENABLED=true`.
- Anonymous users cannot access `/admin/swagger`, `/swagger-ui/**`, or
  `/v3/api-docs/**`.
- Non-admin authenticated users get `403`.
- Admin users can open Swagger in a normal browser without manually copying an
  Authorization header.
- No query-string token is accepted.
- Existing API auth behavior is unchanged.

Operations:

- Rollback is possible by setting `APP_ADMIN_SWAGGER_ENABLED=false` and
  redeploying.
- nginx does not require changes.
- No new DNS is required.
- Monitoring page remains unaffected.

Quality:

- Controller/security tests cover `401`, `403`, and admin success.
- Full `./gradlew test` passes.
- `python3 scripts/check_agent_docs.py` passes if docs references are updated.

## Risks and Mitigations

### Risk: Accidental Public Swagger Exposure

Cause:

- Leaving `permitAll()` on `/swagger-ui/**` or `/v3/api-docs/**`.

Mitigation:

- Remove Swagger `permitAll`.
- Add regression tests proving anonymous access fails.
- Deploy first with springdoc disabled.

### Risk: Browser Loads UI But API Docs Fetch Fails

Cause:

- Protecting only the HTML page but not correctly allowing authenticated access
  to `/v3/api-docs`.

Mitigation:

- Protect both UI and JSON endpoints with the same admin-cookie manager.
- Test in browser and MockMvc.

### Risk: Too Many DB Reads For Swagger Assets

Cause:

- Each Swagger UI asset request validates refresh cookie and loads user.

Mitigation:

- Admin traffic is low, so this is acceptable initially.
- If needed, allow static Swagger assets but protect `/admin/swagger` and
  `/v3/api-docs/**`.
- Do not cache admin decisions across requests until there is evidence of a
  real performance problem.

### Risk: Production "Try It Out" Mutates Data

Cause:

- Swagger UI can execute real production API calls if an admin supplies a valid
  access token.

Mitigation:

- Disable supported submit methods in production initially.
- Treat production Swagger as contract viewing, not production API playground.
- Use local or staging for mutation tests.

### Risk: OpenAPI Shows Internal Endpoints

Cause:

- springdoc can include all controllers unless excluded.

Mitigation:

- Review generated paths before enabling.
- Exclude `/api/internal/**` and `/actuator/**`.
- Mark internal controllers hidden if needed.

## Implementation Checklist

- [x] Generalize `AdminMonitoringPageAccessService` to reusable admin cookie access service.
- [x] Add admin Swagger refresh-cookie authentication bridge.
- [x] Replace Swagger `permitAll()` in `SecurityConfig`.
- [x] Add `/admin/swagger` entry route.
- [x] Add production feature flag properties.
- [x] Add no-store headers for Swagger/admin docs paths.
- [x] Exclude internal paths from OpenAPI if needed.
- [x] Add security tests for anonymous, non-admin, admin cases.
- [x] Run `cd api-server && ./gradlew test`.
- [x] Run `python3 scripts/check_agent_docs.py`.
- [ ] Deploy with flag off and verify still closed.
- [ ] Enable flag and verify admin browser access.

## Recommendation

Proceed with Option F.

Do not implement a public Swagger UI with only API-call authorization. Do not
use query-string tokens. Do not use a separate Basic Auth password unless the
admin-cookie approach is blocked.

The best first production version is:

```text
/admin/swagger -> protected redirect to springdoc Swagger UI
/swagger-ui/** -> protected by admin refresh cookie
/v3/api-docs/** -> protected by admin refresh cookie
APP_ADMIN_SWAGGER_ENABLED -> controls whether springdoc exists in prod
```

This gives the team a normal web-page experience while preserving the production
security boundary.

## References

- springdoc OpenAPI properties: https://springdoc.org/#properties
- Spring Security authorize HTTP requests: https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html
