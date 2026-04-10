# Generation Flow

## API 흐름

- `POST /api/v1/projects/{id}/generations`
- `GET /api/v1/projects/{id}/generations/{generationRequestId}`
- `GET /api/v1/projects/{id}/generations/{generationRequestId}/artifacts/{artifactType}`

## 사용자 의미

- 승인된 기획안 이후 guide 페이지로 이동한다.
- guide/script preview와 quality surface를 함께 보여준다.
- Scene별 대본, 자막 스타일, 촬영 가이드, 바이럴 포인트, CTA가 노출돼야 한다.
- generation failure가 있으면 retry 방향과 조치 메시지가 보여야 한다.
