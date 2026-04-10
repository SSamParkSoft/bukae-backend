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
