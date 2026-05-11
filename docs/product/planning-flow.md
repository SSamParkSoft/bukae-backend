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
  - shoot environment
  - core material
- 고정 입력 수집 단계는 선택형-first를 따른다.
  - category, face exposure mode, target duration bucket은 버튼 / 칩 / 셀렉트로 먼저 잠근다.
  - `shootPlanned`는 직접 촬영 예정 여부로 저장되며, `shootEnvironment`의 조건부 필수 여부를 결정한다.
  - `shootEnvironment`는 촬영 / 제작 조건의 canonical input이다.
- `AI 기획 pt.1`은 더 이상 "기획안 선택 브리지"가 아니라 부족 슬롯 인터뷰 화면이다.
  - 분석 + 프리세팅만으로 충분하지 않은 슬롯을 AI가 계산한다.
  - 프론트 8개 카테고리는 Spring에서 각각 다른 category로 보존하고, AI worker가 category별 질문 프로필을 선택한다.
  - pt.1 질문 생성은 fast question engine의 LLM 1회 호출로 끝내야 한다.
  - 자유서술 분류는 `bukae-ai`의 `pt1_text_field_classifier_prompt` LLM 호출만 canonical source이며, 실패 시 부족 슬롯 질문으로 회수한다.
  - pt.1에서는 후보 기획안 생성, blueprint 생성, critic bundle, repair loop를 실행하지 않는다.
  - 부족 슬롯 중 우선순위가 높은 질문 카드를 동시에 노출한다.
  - LLM 질문 생성 결과가 target slot 일부를 누락하면 전체 activity를 실패시키지 않고, 누락 slot만 category별 안전 질문으로 보강한다.
    - 이 fallback은 점수/충분성 판단이 아니라 질문 surface 복구 전용이다.
    - LLM 호출 실패, timeout, 텍스트 분류 실패는 낮은 품질 기본값으로 대체하지 않고 실패 surface로 남긴다.
  - 각 카드에는 질문 번호, 질문 본문, 분석 근거 요약, 선택지 버튼이 함께 있어야 한다.
  - 사용자는 카드형 선택지 또는 폼으로 빠르게 응답하고, 모든 pt.1 질문이 끝나면 pt.2 또는 다음 단계로 넘어간다.
- 상품홍보 기준 질문 우선순위는 `core_subject -> target_audience -> hook_point -> story_direction -> core_message -> target_reaction -> proof_source -> cta_goal -> production_constraints`다.
- 각 질문은 분석 근거를 먼저 보여주고, 선택지형 응답과 `직접 입력`을 함께 제공해야 한다.
- 답변이 부족하면 같은 슬롯에 대해 최대 2회까지 보완 질문을 허용한다.
- `candidateAngles`는 pt.1의 주인공이 아니라 보조 컨텍스트다. winning angle 확정은 pt.2 또는 내부 planning 상태에서 처리할 수 있다.

## projection 기대값

- 현재 질문과 남은 슬롯이 표시돼야 한다.
- pt.1 렌더링용 질문 surface는 현재 부족 슬롯/필드 수만큼 읽을 수 있어야 한다.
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
- 최종 기획안 생성 완료 상태와 보정 필요 상태가 구분돼야 한다.
- `clarifyingQuestions`는 분석 근거 기반 질문과 선택지를 함께 담아야 한다. AI worker는 pt.1 fast question engine으로 `PRODUCT_PROMOTION` 기준표, intake fixed inputs, benchmark compact context만 사용해 질문을 만든다.
- 전체 benchmark raw payload는 pt.1 질문 prompt에 넣지 않는다.
- pt.1 질문 LLM은 질문 문구와 선택지 개인화를 담당한다.
- 자유서술 선분류는 별도 LLM classifier가 담당하고, 필드 충분성 / readiness 평가는 `slot_readiness_evaluator_prompt` LLM 평가를 canonical 기준으로 사용한다.
- deterministic code는 schema validation, 허용 slot 필터링, 질문 중복 제거에만 사용한다.
- LLM 질문 보정 결과는 너무 짧은 질문, 중복 선택지, 허용되지 않은 slot, 슬롯 중복을 제거한 뒤 안전한 값만 overlay한다.
- normalize 이후 target slot 질문이 빠진 경우에는 누락 slot만 fallback 질문으로 채운다. 이때 `source=fallback`을 남겨 운영 로그와 QA에서 LLM 누락을 식별할 수 있어야 한다.
- 질문 생성 중에는 pt.1 질문 대기 텍스트 카드를 노출하지 않고, 큰 `bukae.svg` 로고 인디케이터를 보여준다.
- pt.1 답변은 `POST /planning/messages`에 `messageType=slot_answer`와 `payload.answer_source=planning_pt1`로 제출한다.
- 답변 payload는 `question_id`, `slot_key`, `selected_option_id`, `selected_option_label`, `selected_option_value`를 포함해야 하며, backend는 이를 `planning_messages.payload`에 저장해 AI context로 넘긴다.
- `canonicalSlotState`는 필수 슬롯과 supporting slot의 상태, 열린 슬롯, 다시 열린 슬롯을 보여줘야 한다.
- supporting slot에는 고정 입력에서 잠근 값이 함께 반영돼야 한다.
  - `target_duration_sec`
  - `face_plan`
  - `shoot_planned`
  - `shoot_environment`
  - `core_material`
- `canonicalSlotState.source_prefill`은 AI 자유서술 분류 결과를 담는다.
  - backend는 이를 직접 생성하지 않는다.
  - planning / generation은 fact sheet 값이 비어 있을 때 `source_prefill.subject_card`와 `source_prefill.slot_prefill`을 fallback context로 사용한다.
- category별로 질문 우선순위가 달라질 수 있다는 사실이 projection에서도 드러나야 한다.

## pt.1 -> pt.2 전환 계약

- pt.1의 `다음 단계` 버튼은 내려온 pt.1 질문을 모두 답변했을 때만 활성화한다.
- pt.1 결과가 `planningArtifacts.pt1_question_context.ready_to_finalize=true`이고 `clarifyingQuestions`가 비어 있으면 pt.2를 열지 않고 `finalize_planning`을 보낼 수 있다.
- 사용자가 pt.2로 진입하면 `POST /planning/messages`에 `messageType=planning_workspace_entered`를 보낸다.
- `planning_workspace_entered` payload는 `planning_session_id`, `answered_question_ids`, `answered_count`, `selected_angle_id`를 포함한다.
- `planning_workspace_entered`는 heavy planning 시작 트리거가 아니라 `detail interview mode entered` 기록이다.
- `slot_answer`는 pt.1 슬롯 저장 / 경량 병합만 수행하고, 답변마다 heavy planning pipeline을 실행하지 않는다.
- pt.2의 `free_text` / `revision_note`는 detail-gap 질문 1개를 갱신하는 경량 루프만 실행한다.
- pt.2 답변 payload의 `question_text`와 `raw_answer`는 AI worker가 `pt2_context_evidence`로 보존한다.
  - LLM readiness evaluator는 이 evidence를 교차 슬롯 근거로 참고한다.
  - 예: `proof_source` 질문의 "소파 아래 먼지"와 `core_message` 질문의 "손이 닿지 않는 곳까지 관리된다"는 `hook_point`, `production_constraints` 판단에도 참고될 수 있다.
- LLM evaluator가 `can_generate_filming_guide=true`와 `blocking_slots=[]`를 반환하면 detail-gap selector는 추가 질문을 만들지 않고 `detail_gap_state.is_sufficient=true`, `remaining_gap_count=0`, `next_question=null`을 반환한다.
- `weak_slots`는 optional improvement로만 취급한다. MVP에서는 weak slot 때문에 최종 기획안/촬영가이드 생성을 지연하지 않는다.
- pt.2에서 추가 질문이 없고 `planningArtifacts.ready_to_finalize=true` 또는 `planningSurface.ready_to_finalize=true`이면 `finalize_planning`을 보낼 수 있다.
- 최종 기획안/브리프/blueprint 생성을 시작할 때만 `messageType=finalize_planning`을 보낸다.
- `finalize_planning`만 planning heavy pipeline을 1회 실행한다.
- MVP에서는 finalize 완료 시 최종 기획안을 내부 승인 처리하고 `projectStatus=BRIEF_APPROVED`, `currentStep=GENERATION`으로 전환한다.
- 사용자는 별도 브리프 승인/수정 화면을 거치지 않는다. 촬영가이드/스크립트 artifact는 finalize 완료 후 `POST /api/v1/projects/{projectId}/generations`로 생성한다.
- pt.2 채팅 transcript는 사용자/assistant 대화만 보여준다.
- `planning_summary`, `candidate_angles`, `system_summary`, `refresh_request`, `planning_workspace_entered`, `finalize_planning`는 내부 control message로 보고 숨긴다.

## pt.2 UI 계약

- pt.2는 Figma `AI기획2` 시안을 기준으로 채팅 workspace를 보여준다.
- assistant avatar는 assets의 `material-symbols-light_computer-outline.svg`를 사용한다.
- user avatar는 assets의 `weui_me-outlined.svg`를 사용한다.
- 채팅 thread는 입력창 위 남은 높이 안에서 세로 스크롤된다.
- 메시지를 화면에 맞추기 위해 최근 N개로 자르지 않고 전체 transcript를 렌더링한 뒤 스크롤로 탐색한다.
- pt.2는 heavy planning 결과 화면이 아니라 detail 질문 대화 화면이다.
- 한 번에 질문 1개만 보여주고, 답변을 반영한 뒤 다음 질문을 계산한다.
- heavy planning은 pt.2 대화 중 실행하지 않고, 최종 기획안 생성 직전에 1회만 실행한다.
- `planningArtifacts.ready_to_finalize=true` 또는 `planningSurface.ready_to_finalize=true`이고 `clarifyingQuestions`가 비어 있으면 frontend는 최종 기획안 생성 버튼을 노출한다.
- `planning_readiness.can_generate_filming_guide=true`와 `planning_readiness.blocking_slots=[]`가 동시에 성립하면 frontend는 weak slot 잔존 여부와 관계없이 완료/생성 대기 상태로 전환할 수 있다.
