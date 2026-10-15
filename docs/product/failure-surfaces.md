# Failure Surfaces

## Source access restriction (2026-10-15)

- `SOURCE_AGE_RESTRICTED`: explicit age-restricted provider response; frontend copy is “연령 제한이 있는 영상은 분석할 수 없습니다. 다른 영상 링크를 입력해 주세요.”
- `SOURCE_ACCESS_RESTRICTED`: restricted-page response without a confirmed age reason; frontend copy is “원본 플랫폼에서 접근이 제한된 영상입니다. 공개된 다른 영상 링크를 입력해 주세요.”
- Both codes are non-retryable, preserved through typed workflow failure and public projection. Frontend resources select copy by code; provider descriptions are not displayed. The restriction path stops before Gemini and does not retry or bypass the restriction via another source provider.
- Legacy failure protocol/settlement behavior remains unchanged; the exact additive code contract is documented in `docs/architecture/ai-backend-contracts.md`.

## source -> page 의미

- `benchmark`, `reference`, `category`
  - URL 입력 및 멀티모달 분석 화면
- `intake`
  - 고정 입력 수집 화면
- `planning`
  - 슬롯 인터뷰와 꼬리질문 화면
- `generation`
  - 산출물 가이드 화면

## UX 규칙

- retryable이면 같은 단계에서 다시 시도 버튼이 보여야 한다.
- non-retryable이면 조치 메시지가 보여야 한다.
- project detail, planning, generation 응답이 같은 failure surface를 공유해야 한다.
- fallback 분석 모드가 있으면 화면에도 일관되게 노출돼야 한다.

## Retry 계약

프론트는 stage별 조회 API를 polling하다가 `failure != null`이면 polling을 멈춘다.

- `failure.retryable=false`
  - 버튼 없이 `summary`, `suggestedAction`을 보여준다.
- `failure.retryable=true`
  - 같은 단계의 다시 시도 버튼을 보여준다.
  - 프론트는 LLM을 직접 재시도하지 않고 backend retry API만 호출한다.

stage별 retry action:

- `source=planning`
  - PT1/planning 초기화 실패는 `POST /api/v1/projects/{projectId}/planning/retry`를 호출한다.
  - backend는 최신 intake 제출값을 재사용해 workflow signal을 다시 큐잉한다.
- `source=generation`
  - `POST /api/v1/projects/{projectId}/generations`를 다시 호출한다.
  - 실패한 `generationRequestId`를 재사용하지 않고 새 generation request를 만든다.
- `source=benchmark`
  - 기존 benchmark 제출 API를 다시 호출한다.
  - 너무 긴 영상, 인증 필요처럼 사용자 입력 수정이 필요한 failure는 non-retryable로 둔다.

retry request가 accept되면 backend는 stale failure를 clear하고 pending response를 반환한다.

## Retry attempt fencing

재시도는 같은 작업을 다시 누르는 것이 아니라 새 attempt를 시작하는 것이다.

- planning retry는 기존 planning session을 유지하되 내부 `activeAttemptId`를 새로 발급한다.
- `submitIntake` 기반 PT1 retry signal은 `normalizedPayload.__retryReason=planning_retry`와 `normalizedPayload.__retryAttemptId`를 포함한다.
- AI worker는 planning result/failure persistence payload에 `attemptId`를 전달한다.
- backend는 callback의 `attemptId`가 현재 `activeAttemptId`와 다르면 stale callback으로 보고 project/view 상태를 변경하지 않는다.
- generation retry는 새 `generationRequestId`를 발급한다.
- backend는 generation completion/failure callback의 `generationRequestId`가 현재 `generationView.generationRequestId`와 다르면 stale callback으로 보고 무시한다.

이 규칙 때문에 이전 attempt가 늦게 성공하거나 실패해도 새 retry 상태를 덮지 않는다.

## 운영 알림 규칙

- Controller 레벨 `BusinessException`은 사용자에게 표준 `ErrorResponse`로 반환한다.
- 기본 운영 정책은 4xx `BusinessException`을 Slack으로 보내지 않는다. refresh 만료, validation, 권한 거부 같은 예상 가능한 사용자/클라이언트 오류는 로그와 응답 traceId로 추적한다.
- 5xx 성격의 `BusinessException`은 `SlackWebhookService.sendCriticalAlert`로 보낸다.
- 필요한 경우에만 `app.alert.business-4xx.enabled=true`로 4xx warning alert를 임시 활성화한다. 상시 운영 기본값은 false다.
- Discord webhook은 추후 별도 formatter와 field length 제한 정책을 둔 뒤 도입한다.
- 알림 context에는 최소 아래 항목을 포함한다.
  - `TraceId`
  - `User`
  - `API` (`METHOD path?query`)
  - `Status`
  - `Error Code`
  - `Client IP`
  - `Why`
  - `Request Payload`
- payload는 가능한 경우 request body snippet을 포함하되, token/password/secret/apiKey 계열 필드는 마스킹하고 길이를 제한한다.
- Slack/외부 알림은 비동기로 보내며, 실패하더라도 원래 API 응답을 실패시키지 않는다.
