# Planning Flow

## API 흐름

- `GET /api/v1/projects/{id}/planning`
- `POST /api/v1/projects/{id}/planning/messages`
- `POST /api/v1/projects/{id}/planning/refresh-options`
- `GET /api/v1/projects/{id}/briefs`
- `POST /api/v1/projects/{id}/briefs/{briefVersionId}/approve`
- `POST /api/v1/projects/{id}/briefs/{briefVersionId}/revise`

## 사용자 의미

- planning 응답은 슬롯 인터뷰 질문, 선택지, 부족 슬롯 판단 결과, 기획 방향 제안, 기획안 요약을 담아야 한다.
- 사용자가 선택지에 응답하거나 자유 입력을 하면 `planning/messages`로 전달된다.
- `refresh-options`는 새 기획 방향을 다시 받고 싶을 때 쓰며, backend는 이를 `refresh_request` planning message로 변환한다.
- brief 검토와 승인 흐름은 planning 화면 안에서 이어지지만, 기획안 상세 데이터는 별도 brief API로 조회한다.
- planning은 benchmark 분석을 본 뒤, 고정 입력을 잠근 상태에서 시작하는 인터뷰 단계다.
- planning 전에 아래 고정 입력이 먼저 수집돼야 한다.
  - category
  - face exposure mode
  - target duration bucket
  - shoot planned
  - core material
- 고정 입력 수집 단계는 선택형-first를 따른다.
  - category, face exposure mode, target duration bucket은 버튼 / 칩 / 셀렉트로 먼저 잠근다.
  - `shootPlanned`가 켜지면 `shootEnvironment`를 같은 단계에서 함께 받는다.
- `AI 기획 pt.1`은 더 이상 "기획안 선택 브리지"가 아니라 부족 슬롯 인터뷰 화면이다.
  - 분석 + 프리세팅만으로 충분하지 않은 슬롯을 AI가 계산한다.
  - 부족 슬롯 중 우선순위가 높은 최대 4개를 질문 카드로 동시에 노출한다.
  - 각 카드에는 질문 번호, 질문 본문, 분석 근거 요약, 선택지 버튼이 함께 있어야 한다.
  - 사용자는 카드형 선택지로 빠르게 응답하고, 충분히 채워지면 pt.2로 넘어간다.
- 질문 기본 순서는 `hook_point -> story_direction -> core_message -> target_reaction -> cta_goal` 이지만, category와 intake 상태에 따라 첫 4개 질문 묶음은 달라질 수 있다.
- 각 질문은 분석 근거를 먼저 보여주고, 선택지형 응답과 `직접 입력`을 함께 제공해야 한다.
- 답변이 부족하면 같은 슬롯에 대해 최대 2회까지 보완 질문을 허용한다.
- `candidateAngles`는 pt.1의 주인공이 아니라 보조 컨텍스트다. winning angle 확정은 pt.2 또는 내부 planning 상태에서 처리할 수 있다.

## projection 기대값

- 현재 질문과 남은 슬롯이 표시돼야 한다.
- pt.1 렌더링용 질문 surface는 최대 4개의 카드로 잘라 읽을 수 있어야 한다.
- 각 질문은 아래 필드를 안정적으로 가져야 한다.
  - `questionId`
  - `slotKey`
  - `title`
  - `referenceInsight`
  - `question`
  - `options`
  - `allowCustom`
  - `required`
- `candidateAngles`는 고정 3개가 아니라 기획 방향 제안 집합으로 해석한다.
- brief 승인 가능 상태와 보정 필요 상태가 구분돼야 한다.
- `clarifyingQuestions`는 분석 근거 기반 질문과 선택지를 함께 담아야 한다.
- `canonicalSlotState`는 필수 슬롯과 supporting slot의 상태, 열린 슬롯, 다시 열린 슬롯을 보여줘야 한다.
- supporting slot에는 고정 입력에서 잠근 값이 함께 반영돼야 한다.
  - `target_duration_sec`
  - `face_plan`
  - `shoot_planned`
  - `shoot_environment`
  - `core_material`
- category별로 질문 우선순위가 달라질 수 있다는 사실이 projection에서도 드러나야 한다.
