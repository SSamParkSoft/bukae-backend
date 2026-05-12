# Frontend Contract Change - 2026-05-12

## 배경

planning polling 중 프로젝트가 `FAILED`로 전환된 뒤에도 프론트가 `GET /api/v1/projects/{projectId}/planning`을 계속 호출해 400 응답이 반복되는 이슈가 있었음.

또한 `POST /api/v1/auth/refresh` 응답 body에 `refreshToken`이 포함되어 DevTools Response 탭에서 refresh token이 노출되는 이슈가 있었음.

## 백엔드 변경사항

### Planning 조회

`GET /api/v1/projects/{projectId}/planning`은 planning 단계에서 실패한 프로젝트도 200으로 응답함.

실패 상태 예시:

```json
{
  "projectStatus": "FAILED",
  "currentStep": "PLANNING",
  "planningStatus": "FAILED",
  "failure": {
    "stage": "PLANNING",
    "category": "planning_pt1_failed",
    "summary": "PT1 질문 생성 중 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.",
    "retryable": false,
    "suggestedAction": "잠시 후 다시 시도해 주세요. 반복되면 벤치마크 분석부터 다시 진행해 주세요.",
    "source": "intake",
    "code": "planning_pt1_failed",
    "message": "PT1 질문 생성 중 오류가 발생했습니다. 잠시 후 다시 시도해 주세요."
  }
}
```

`POST /api/v1/projects/{projectId}/planning/messages`와 `POST /api/v1/projects/{projectId}/planning/refresh-options`는 실패한 non-retryable 프로젝트에서는 계속 차단됨.

### Auth refresh

`POST /api/v1/auth/refresh`는 refresh token rotation을 계속 수행함.

새 refresh token은 `Set-Cookie`로만 내려감.
응답 body에는 refresh token을 더 이상 포함하지 않음.

변경 후 응답 body:

```json
{
  "accessToken": "eyJhbGciOi...",
  "accessExpiresIn": 3600,
  "tokenType": "Bearer"
}
```

변경 후 응답 header:

```http
Set-Cookie: refresh_token=...; Path=/; Max-Age=604800; Secure; HttpOnly; SameSite=None
```

`SameSite`와 `Secure` 값은 API 서버 환경변수에 따라 달라질 수 있음.
localhost 프론트에서 운영 API를 붙이는 테스트 환경은 API 서버에 아래 값이 필요함.

```env
APP_COOKIE_SAME_SITE=None
APP_COOKIE_SECURE=true
```

## 프론트 반영 필요사항

### Planning polling

프로젝트 상태 판정에서 `FAILED` 또는 `CANCELLED`를 terminal state로 먼저 처리해야 함.

현재처럼 `currentStep === "PLANNING"`만 보고 planning 상태로 판단하면 `FAILED + PLANNING` 조합에서 불필요한 planning polling이 발생할 수 있음.

권장 판정:

```ts
function isProjectPlanningWorkflow(workflow: ProjectWorkflow): boolean {
  if (workflow.status === 'failed' || workflow.status === 'cancelled') {
    return false
  }
  return workflow.step === 'planning' || workflow.status === 'planningInProgress'
}
```

`GET /planning` 응답에 `failure != null`이 있으면 polling을 중단하고 failure message를 화면에 표시해야 함.

### Auth refresh schema

refresh API 응답 schema에서 `refreshToken`, `refreshExpiresIn`을 필수 필드로 요구하면 안 됨.

권장 schema:

```ts
export const TokenResponseSchema = z.object({
  accessToken: z.string(),
  accessExpiresIn: z.number(),
  tokenType: z.string(),
}).passthrough()
```

프론트는 refresh 성공 시 `accessToken`만 저장하면 됨.
refresh token은 브라우저가 `Set-Cookie`를 통해 HttpOnly cookie로 자동 갱신함.

### Fetch 설정

refresh 요청은 계속 credential 포함이 필요함.

```ts
await fetch('/api/v1/auth/refresh', {
  method: 'POST',
  credentials: 'include',
})
```

Next.js proxy 또는 BFF route를 사용하는 경우에도 최종 API 요청에 cookie가 전달되어야 함.

## QA 체크리스트

- OAuth 로그인 직후 `POST /api/v1/auth/refresh` 응답 body에 `refreshToken`이 없어야 함.
- OAuth 로그인 직후 `Set-Cookie`에 `refresh_token`, `HttpOnly`, 환경에 맞는 `SameSite`, `Secure`가 있어야 함.
- access token 만료 후 refresh 재시도 시 access token만 갱신되고 로그인 상태가 유지되어야 함.
- PT1 생성 실패 프로젝트에서 `GET /planning`이 400이 아니라 200 + `failure`로 내려와야 함.
- `failure != null`이면 planning polling이 중단되어야 함.
- `FAILED + currentStep=PLANNING` 프로젝트에서 `waitFinalizedProject`가 `/planning` 재조회 루프를 만들지 않아야 함.
