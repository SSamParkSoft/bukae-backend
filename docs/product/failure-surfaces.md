# Failure Surfaces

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

## 운영 알림 규칙

- Controller 레벨 `BusinessException`은 사용자에게는 표준 `ErrorResponse`로 반환하되, 운영자에게는 warning alert를 보낸다.
- 현재 구현은 `SlackWebhookService.sendWarningAlert`를 사용한다. Discord webhook은 추후 별도 formatter와 field length 제한 정책을 둔 뒤 도입한다.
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
- Slack/외부 알림 실패는 원래 API 응답을 실패시키지 않는다.
