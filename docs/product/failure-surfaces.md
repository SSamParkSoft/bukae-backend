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
