# Planning Flow

## API 흐름

- `GET /api/v1/projects/{id}/planning`
- `POST /api/v1/projects/{id}/planning/messages`
- `POST /api/v1/projects/{id}/planning/refresh-options`
- `GET /api/v1/projects/{id}/briefs`
- `POST /api/v1/projects/{id}/briefs/{briefVersionId}/approve`
- `POST /api/v1/projects/{id}/briefs/{briefVersionId}/revise`

## 사용자 의미

- planning 응답은 슬롯 인터뷰 질문, 선택지, 기획 방향 제안, 기획안 요약을 담아야 한다.
- 사용자가 선택지에 응답하거나 자유 입력을 하면 `planning/messages`로 전달된다.
- `refresh-options`는 새 기획 방향을 다시 받고 싶을 때 쓰며, backend는 이를 `refresh_request` planning message로 변환한다.
- brief 검토와 승인 흐름은 planning 화면 안에서 이어지지만, 기획안 상세 데이터는 별도 brief API로 조회한다.
- planning은 benchmark 분석을 본 뒤, 고정 입력을 잠근 상태에서 시작하는 인터뷰 단계다.
- planning 전에 아래 고정 입력이 먼저 수집돼야 한다.
  - category
  - face exposure mode
  - target duration bucket
  - upload platforms
  - shoot environment
- 고정 입력 수집 단계는 선택형-first를 따른다.
  - category, face exposure mode, target duration bucket, upload platforms는 버튼 / 칩 / 셀렉트로 먼저 잠근다.
  - 촬영 여부는 묻지 않고 촬영 / 제작 환경만 텍스트로 받는다.
  - 초기 아이디어, 상품 설명, CTA 문구, 보조 메모는 그 다음 보조 입력으로 수집한다.
- 사용자가 이미 가진 아이디어가 있으면 planning 첫 질문 전에 seed로 저장한다.
- 질문 기본 순서는 `hook_point -> story_direction -> core_message -> target_reaction -> cta_goal` 이다.
- 각 질문은 분석 근거를 먼저 보여주고, 선택지형 응답과 `직접 입력`을 함께 제공해야 한다.
- 답변이 부족하면 같은 슬롯에 대해 최대 2회까지 보완 질문을 허용한다.

## projection 기대값

- 현재 질문과 남은 슬롯이 표시돼야 한다.
- `candidateAngles`는 고정 3개가 아니라 기획 방향 제안 집합으로 해석한다.
- brief 승인 가능 상태와 보정 필요 상태가 구분돼야 한다.
- `clarifyingQuestions`는 분석 근거 기반 질문과 선택지를 함께 담아야 한다.
- `canonicalSlotState`는 필수 슬롯과 supporting slot의 상태, 열린 슬롯, 다시 열린 슬롯을 보여줘야 한다.
- supporting slot에는 고정 입력에서 잠근 값이 함께 반영돼야 한다.
  - `target_duration_sec`
  - `face_plan`
  - `upload_platforms`
  - `shoot_environment`
- 초기 아이디어는 `oneLineIntro` 기반 planning seed로 쓰이고, 첫 질문의 후보 생성에 반영돼야 한다.
- category별로 질문 우선순위가 달라질 수 있다는 사실이 projection에서도 드러나야 한다.
