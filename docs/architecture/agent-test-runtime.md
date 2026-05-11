# Agent Test Runtime

`agent-test`는 project 흐름을 사람이 직접 점검하는 QA 콘솔이자, 앞으로 에이전트가 검증 시나리오를 실행할 표준 surface다.

## 문서 목적

- 하네스가 `agent-test` 화면에서 어떤 API / projection / failure contract를 검증해야 하는지 정리한다.
- `tests/ui`의 Playwright smoke 범위 자체는 `docs/harness/ui-smoke-scope.md`를 기준으로 본다.

## 네이밍 위치

- `agent-test`는 제품 브랜딩 이름이 아니라 QA 하네스 이름이다.
- 사용자에게 보이는 라벨은 제품 용어를 쓰더라도, 파일/라우트/테스트/하네스 문서에서는 `agent-test`를 유지한다.
- 상세 결정은 `docs/harness/naming-decision.md`를 기준으로 따른다.

## 검증 대상

- 페이지 전환 contract
- API sequence contract
- projection observable contract
- retry / failure contract

## 주요 페이지

- `/`
- `agent-test.html`
- `agent-test-url.html`
- `agent-test-analysis.html`
- `agent-test-intake.html`
- `agent-test-chat.html`
- `agent-test-guide.html`

## 기대 역할

- URL 입력 -> 분석 -> 고정 입력 -> 슬롯 인터뷰 -> 최종 기획안 확인 -> 산출물 생성 흐름을 실제 API로 재현
- loading / failure / retry 상태를 시각적으로 드러냄
- workflow 결과를 projection/API 기준으로 검증
- `/`는 제품형 시작 허브의 canonical entry로 사용한다.
- `agent-test.html`은 로그인/JWT 상태와 project 시작 상태를 보여주는 허브 화면을 제공한다.
- frontend 화면 요구사항은 참고하되, endpoint와 lifecycle은 backend project runtime 기준을 따른다.
- `/analyze`, `/ai-planning`, `/shooting-guide/{analysisId}` 형태의 단순 endpoint는 agent-test canonical 흐름이 아니다.

## UI 레이어 contract

- `agent-test-runtime.js`는 상태 저장, polling, API 액션, draft 조립을 담당한다.
- `agent-test-config.js`는 페이지 flow, asset URL, category/duration/platform option, step sequence 같은 정적 설정만 담당한다.
- `agent-test-foundation.css`는 font, CSS variables, body/page shell, app width 같은 전역 foundation만 담당한다.
- `agent-test-layout.css`는 header/sidebar/main shell, page frame, desktop breakpoint 같은 공통 layout만 담당한다.
- `agent-test-components.css`는 panel/button/chip/form/common card 같은 재사용 UI 컴포넌트만 담당한다.
- `agent-test-pages.css`는 hub/url/analysis/intake/chat/guide 화면별 스타일만 담당한다.
- `agent-test-view-common.js`는 브랜드/아이콘, guard page, experience sidebar/nav 같은 공통 view helper만 담당한다.
- `agent-test-page-start.js`는 시작 화면과 URL 입력 화면의 순수 마크업 builder만 담당한다.
- `agent-test-page-analysis.js`는 분석 화면의 page shell, loading shell, tabs shell만 담당한다.
- `agent-test-analysis-tabs.js`는 썸네일/훅/구조/딥다이브 내부 카드 builder만 담당한다.
- `agent-test-page-chat.js`는 AI 기획 pt.1 / pt.2 화면의 page shell, 질문 카드, 채팅 transcript/composer 같은 planning view renderer만 담당한다.
- `agent-test-page-guide.js`는 촬영가이드 & 스크립트 화면의 page shell, scene 카드, review command, artifact drawer renderer만 담당한다.
- `agent-test-modern-ui.js`는 최종 페이지 렌더링을 담당한다.
- `agent-test-modern-ui.css`는 호환 목적의 import stub로만 남기고, 신규 수정은 분리된 CSS 파일에서 진행한다.
- 두 스크립트가 함께 로드되는 페이지에서는 runtime이 modern-ui 렌더러가 있으면 그쪽으로 위임한다.
- fatal error / missing project 같은 공통 fallback surface도 가능하면 modern-ui 렌더러를 먼저 사용한다.
- hub/url/analysis/chat/guide 같은 페이지별 렌더도 동일한 방식으로 modern-ui를 우선 사용하고, runtime 본문은 fallback renderer로만 남긴다.
- runtime fallback renderer는 상태 확인용 진단 패널 수준만 유지하고, 실제 작업 UI는 modern-ui에서만 확장한다.
- 새 UI 변경은 가능하면 modern-ui에 먼저 반영하고, runtime에는 상태/action helper만 유지한다.
- 현재 QA 기준은 desktop Chrome만 유지한다. 모바일/태블릿 layout은 이 프로젝트의 검증 범위가 아니다.

## 현재 페이지 역할 메모

- `/`
  - 제품형 시작 허브의 canonical entry다.
  - 내부적으로는 기존 hub renderer를 재사용하지만, 기본 문서/링크 진입점은 `/`를 사용한다.
- `agent-test.html`
  - legacy/compat hub 경로다.
  - `/`와 같은 hub renderer를 사용한다.
  - JWT가 없으면 Google 로그인 버튼만 표시한다.
  - JWT가 있으면 프로젝트 생성 버튼만 표시한다.
  - 기존 project가 있으면 `현재 프로젝트 이어가기` 링크를 보조 액션으로 표시할 수 있다.
- `agent-test-url.html`
  - 벤치마크 URL 단일 입력만 받는다.
  - URL 제출 API도 `sourceUrl`만 전송한다.
- `agent-test-analysis.html`
  - normalized analysis tab이 있으면 결과 화면을 렌더링한다.
  - 결과가 준비되지 않았으면 로고 기반 loading skeleton 화면을 유지한다.
- `agent-test-intake.html`
  - 현재 구현은 `기획 프리세팅` 전용 화면이다.
  - category preset, face exposure, target duration, shoot planned, core material만 현재 UI에서 받는다.
- `agent-test-chat.html`
  - planning workspace와 최종 기획안 확인을 한 화면에서 다룬다.
- `agent-test-guide.html`
  - generation 결과, review command, artifact drawer를 한 화면에서 다룬다.

## 분석 후 고정 입력 원칙

- `agent-test-analysis`는 benchmark 결과를 먼저 보여주고, 사용자는 그 결과를 읽은 뒤 `agent-test-intake`에서 기획 설정을 시작한다.
- `agent-test-analysis`는 더 이상 category나 reference dimension을 받지 않는다.
- `agent-test-intake`는 빈 intake 폼이 아니라 `analysis -> fixed input` handoff surface다.
- 현재 구현 intake는 planning 전에 아래 고정 입력만 선택형-first로 잠근다.
  - category
  - face exposure mode
  - target duration bucket
  - shoot planned toggle
  - core material
- face exposure mode의 canonical 값은 아래를 따른다.
  - `face-cam`
  - `part-shot`
  - `voiceover`
  - `no-face`
- duration bucket은 아래 대표값으로 저장한다.
  - `15`
  - `30`
  - `45`
  - `60`
- 현재 하네스 UI는 `shootPlanned`를 입력 영역 토글로만 노출하고, canonical 촬영 제약은 `shootEnvironment`로 저장한다.
- 선택형으로 잠글 수 있는 필드는 textarea보다 위에 배치한다.
- reference dimension은 analysis 단계에서 받지 않고, planning 질문 중 자연어 선택지로 수집한다.

## 분석 화면 normalized section 목표

- 분석 화면은 frontend 카드 요구를 아래 3개 section으로 흡수한다.
  - `thumbnail`
  - `hook`
  - `structure`
- 현재 하네스는 기존 `hookSummary`, `persuasionStructureSummary`, `editPace`, `subtitleStyleSummary`, `narrationStyleSummary`, `analysisRawPayload` 값을 보조 데이터로 보관하되, 분석 화면 primary UI는 normalized tabs가 있을 때만 렌더링한다.
- `thumbnail` section은 AI의 `thumbnail_analysis`를 우선 표시하며, 이미지 출처(`source`), 첫 프레임 fallback 여부(`fallbackUsed`), 시도한 후보 소스(`attemptedSources`)를 함께 노출한다.
- 첫 프레임 fallback은 플랫폼 썸네일, `yt-dlp` thumbnail 후보, OpenGraph/Twitter meta image 후보가 모두 실패한 경우의 최후 수단으로만 표시한다.
- 댓글 원문 분석과 댓글 교차검증은 공식/안정 수집 경로가 확정될 때까지 분석 화면에서 노출하지 않는다.
- 고도화 목표는 `BenchmarkAnalysisResponse`가 frontend에서 바로 읽을 수 있는 normalized section을 제공하고, UI가 raw payload path 추측에 의존하지 않도록 만드는 것이다.
- normalized section의 세부 field는 frontend 초안을 그대로 확정하지 않고, backend/AI가 안정적으로 제공 가능한 값부터 계약화한다.

## planning 질문 contract

- `agent-test-chat`은 자유대화 UI가 아니라 슬롯 인터뷰 workspace여야 한다.
- `AI 기획 pt.1`은 추천 기획안 선택 화면이 아니라, 부족한 정보를 AI가 질문 카드로 꺼내는 인터뷰 시작 화면이어야 한다.
- 질문 카드가 아직 준비되지 않은 동안 pt.1은 텍스트형 "질문 생성 대기" 카드를 보여주지 않고, 큰 `bukae.svg` 로고 인디케이터만 중앙에 표시한다.
- pt.1은 아래 규칙을 따른다.
  - frontend가 보낸 8개 카테고리 중 하나를 기준으로 category별 fast question profile을 선택한다.
  - 분석 + intake만으로 부족한 슬롯을 계산한다.
  - 전체 benchmark raw payload가 아니라 benchmark compact context만 질문 생성에 사용한다.
  - 사용자가 직접 텍스트필드에 적은 값은 frontend/backend rule로 판정하지 않는다.
  - AI worker는 intake와 pt.1 직접입력/폼 답변을 모아 `pt1_text_field_classifier_prompt` LLM 분류를 먼저 수행하고, 그 결과를 `canonicalSlotState.source_prefill`에 반영한다.
  - 텍스트 분류는 LLM-only이며, 실패 시 rule-based fallback으로 채우지 않는다.
  - 텍스트 분류가 `generic_product_category`이면 상품정보 form을 유지하고, `concrete_product_info`이면 다음 부족 슬롯으로 넘어갈 수 있다.
  - 질문 생성은 LLM 기반 fast PT1 engine이 수행한다.
  - LLM 응답이 target slot 일부를 누락하면 누락 slot만 category별 안전 질문으로 보강한다. 이는 질문 surface 복구용이며, 점수/충분성 판단에는 사용하지 않는다.
  - LLM 호출 실패, timeout, 텍스트 분류 실패는 fallback 질문으로 덮지 않고 activity 실패로 남긴다.
  - 후보 기획안 생성, blueprint 생성, critic bundle, repair loop는 pt.1에서 실행하지 않는다.
  - 질문 카드는 고정 개수로 자르지 않고 현재 부족한 슬롯/필드에 필요한 만큼 보여준다.
  - 각 카드에는 질문 번호, 질문 본문, 분석 근거 텍스트, 응답 UI가 함께 있다.
  - 기본 응답 UI는 카드형 선택지 + 직접 입력이다.
  - `core_subject`가 상품군명 수준으로 vague이면 선택지 대신 상품정보 폼을 렌더링한다. 폼은 상품명/모델명, 상품 URL, 가격대, 핵심 기능, 차별점, 근거/장면을 받는다.
  - 선택/직접 입력/폼 답변은 `POST /projects/{id}/planning/messages`에 `messageType=slot_answer`, `payload.answer_source=planning_pt1`로 즉시 저장한다.
  - 폼 답변은 `payload.answer_type=form`, `payload.field_values`를 포함한다.
  - 다음 단계 버튼은 PT1 자동 저장 debounce timer와 진행 중인 `slot_answer` 요청이 모두 끝난 뒤에만 활성화한다.
  - 사용자가 저장 완료 직전에 다음 단계 버튼을 누르는 경우, frontend는 남은 PT1 자동 저장을 즉시 flush/await한 뒤 `planning_workspace_entered`를 보낸다.
  - 필수 슬롯 충족도가 기준선에 도달하면 pt.2로 넘어간다.
  - 현재 하네스 기준선은 `canonicalSlotState.required_slots` 중 최소 3개 이상 충족과 `canonicalSlotState.priority_slots` 상위 2개 충족이다.
- `candidateAngles`는 pt.1의 핵심 surface가 아니라 보조 surface다.
- 상품홍보 질문 우선순위는 아래 필수 슬롯을 따른다.
  1. `core_subject`
  2. `target_audience`
  3. `hook_point`
  4. `story_direction`
  5. `core_message`
  6. `target_reaction`
  7. `proof_source`
  8. `cta_goal`
  9. `production_constraints`
- 각 질문은 가능하면 분석 근거를 먼저 보여주고, 선택지형 응답을 우선 제시해야 한다. 단, 사용자가 직접 식별 정보를 적어야 하는 상품 구체화 슬롯은 form을 우선한다.
- 각 질문은 typed contract를 지향한다.
  - `questionId`
  - `slotKey`
  - `title`
  - `referenceInsight`
  - `question`
  - `options`
  - `allowCustom`
  - `required`
  - `reasonWhyAsked`
- MVP 이후 카테고리에 따라 첫 질문 슬롯은 달라질 수 있다.
  - 자기서사형 / 브이로그형: `hook_point`, `story_direction`, `achievement_point`, `target_reaction`
  - 리뷰형: `product_proof`, `core_message`, `target_reaction`, `cta_goal`
- 사용자의 답변이 부족하면 같은 슬롯에 대해 최대 2회까지 보완 질문을 허용한다.
- pt.1 통과 기준은 현재 화면에 내려온 PT1 질문에 모두 답변하는 것이다.
- `canonicalSlotState.readiness_level`은 상태 표시와 방어적 fallback 판단에만 사용한다.
- pt.2 진입은 `messageType=planning_workspace_entered` planning message로 기록한다.
  - payload에는 `planning_session_id`, `answered_question_ids`, `answered_count`, `selected_angle_id`를 담는다.
  - 프론트는 현재 planning session의 `planning_workspace_entered` 메시지가 있으면 pt.2 workspace로 렌더링한다.
  - backend는 `planning_workspace_entered`에서 Temporal signal을 보내지 않고 기존 PT1 질문 surface를 비운다.
  - backend는 `planningArtifacts.ready_to_finalize=true`와 `planningSurface.ready_to_finalize=true`를 내려 finalize 버튼 조건을 만든다.
- pt.2 사용자 답변은 `messageType=free_text`를 유지하되 payload에 `event_type=pt2_answer`, `answer_source=planning_pt2`, `slot_key`, `question_id`, `question_text`, `raw_answer`를 포함한다.
  - AI runtime은 이 payload를 기준으로 질문 맥락과 답변을 함께 canonical slot에 병합하고 같은 슬롯의 추가 질문 횟수를 계산한다.
  - AI runtime은 pt.2 질문/답변 묶음을 `pt2_context_evidence`로 보존해 LLM readiness evaluator에 전달한다.
  - selector는 LLM evaluator가 score=2 usable 이상으로 판정한 pt.2 답변 슬롯을 반복 질문하지 않는다. blocking 목록에 남아 있더라도 사용자가 기획자/감독 역할의 디테일을 더 쓰게 만들지 않는다.
  - 답변 점수와 충분성 평가는 frontend/backend rule이 아니라 AI worker의 LLM readiness evaluator가 수행한다.
  - 프론트는 transcript가 이미 있더라도 최신 `clarifyingQuestions[0]`를 마지막 assistant 말풍선으로 렌더링한다.
- pt.2 운영 정책은 `docs/product/planning-exit-criteria.md`의 정책 문장을 따른다.
  - PT2는 사용자를 전략기획자로 만드는 단계가 아니라, AI가 최종 기획안과 촬영가이드를 만들 최소 충분 단서를 확보하는 단계다.
  - 촬영 구도, 연출, 감정 표현, 장면 순서는 AI가 추론할 수 있는 실행 디테일로 본다.
- `slot_answer`는 pt.1 슬롯 저장 / 경량 병합만 수행하고, 답변마다 heavy planning pipeline을 실행하지 않는다.
- pt.2는 Figma `AI기획2` 시안을 기준으로 채팅형 workspace를 렌더링한다.
  - assistant avatar는 `material-symbols-light_computer-outline.svg`를 사용한다.
  - user avatar는 `weui_me-outlined.svg`를 사용한다.
  - 채팅 thread는 입력창 위 남은 높이 안에서 `overflow-y: auto`로 스크롤된다.
  - `planning_summary`, `candidate_angles`, `system_summary`, `refresh_request`, `planning_workspace_entered` 같은 control message는 transcript에 노출하지 않는다.
  - PT2 assistant 질문 이력은 `clarifying_question` message로 누적하고, transcript에서는 생성시간 오름차순으로 보여준다.
  - 현재 projection의 `clarifyingQuestions[0]`가 이미 `clarifying_question` transcript에 있으면 중복 렌더링하지 않는다.
  - pt.2 next rail은 가이드 화면으로 바로 이동하지 않는다. 먼저 `ready_to_finalize` 상태에서 `finalize_planning`을 보내고, 생성된 `REVIEW_READY` 최종 기획안을 내부 확정 처리한 뒤 guide/generation 단계로 이동한다.
  - 최종 기획안이 생성되면 chat workspace에 제목, 상태, 요약, 핵심 슬롯 preview를 표시한다.
  - MVP에서는 유저에게 별도의 브리프 승인/수정 선택지를 노출하지 않는다. 내부 `BriefVersion`/approve API는 generation 전제 조건을 만족시키기 위한 시스템 구현 디테일이다.
  - guide 화면은 generation preview가 없을 때 placeholder scene을 만들지 않고 pre-generation empty state를 표시한다.

## AgentTestFlow trace contract

- agent-test runtime은 비동기 planning/generation 흐름을 브라우저 콘솔에 `[AgentTestFlow]` prefix로 구조화 로깅한다.
- trace는 기본 활성화이며, 필요 시 브라우저 콘솔에서 `localStorage.setItem("bukae.agent-test.trace", "off")`로 끌 수 있다.
- trace payload에는 토큰/JWT/원본 URL/긴 자유 입력 전문을 남기지 않고, 아래 진단용 요약만 남긴다.
  - page, projectId, projectStatus, currentStep
  - planning sessionId, mode, status, readyToFinalize, questionCount, currentQuestion id/slot/title
  - draft PT1 답변 수, PT2 workspace pending/ready, 현재 입력 길이
  - 최신 최종 기획안 status/id, generation status/id, loading action
- 주요 event는 아래와 같다.
  - `planning:bundle-refreshed`: planning/brief projection 조회 후 UI가 어떤 상태를 볼 수 있는지 확인한다.
  - `planning:render-decision`: pt.1/pt.2/finalize/최종 기획안 카드 중 어떤 화면 분기로 렌더링했는지 확인한다.
  - `planning:pt1-answer-submit`, `planning:pt1-answer-response`: PT1 카드 답변 저장 전후 payload slot/question 매핑을 확인한다.
  - `planning:workspace-enter-submit`, `planning:workspace-enter-response`: PT1 완료 후 PT2 workspace 진입 signal 전후를 확인한다.
  - `planning:pt2-answer-submit`, `planning:pt2-answer-response`: PT2 채팅 답변이 `answer_source=planning_pt2`, `slot_key`, `question_id`를 포함하는지 확인한다.
  - `planning:finalize-submit`, `planning:finalize-response`: 충분성 충족 후 최종 기획안 생성 요청/응답을 확인한다.
  - `planning:final-plan-approve-start`, `planning:final-plan-approve-response`: 내부 최종 기획안 확정 API 통과 여부를 확인한다.
  - `generation:create-submit`, `generation:create-response`, `generation:bundle-refreshed`: 촬영가이드/스크립트 생성 요청과 polling 결과를 확인한다.
- 화면이 의도와 다르게 멈췄을 때는 같은 projectId 기준으로 가장 마지막 `planning:*` event의 `readyToFinalize`, `currentQuestion`, `brief.status`, `loading.action`을 먼저 본다.

## 현재 intake surface 메모

- `agent-test-intake`는 이제 `기획 프리세팅` 전용 화면으로 동작한다.
- 화면 입력은 아래 값을 기준으로 한다.
  - category preset
  - face exposure preset
  - target duration
  - shoot planned toggle
  - shoot environment
  - core material
- 카테고리 UI surface는 아래 버튼 세트를 사용한다.
  - `PRODUCT_PROMOTION`
  - `INFORMATION`
  - `REVIEW`
  - `VLOG`
  - `SELF_NARRATIVE`
  - `CHALLENGE_MEME`
  - `INTERVIEW_TALK`
  - `TUTORIAL`
  - `CUSTOM`
- backend project category는 기존 canonical enum을 유지하고, intake payload의 `categoryCustom`에 UI alias 또는 직접 입력값을 함께 남긴다.
- intake 제출 시 아래 프리세팅 필드를 함께 보낸다.
  - `categoryCustom`
  - `faceExposurePlan`
  - `faceExposureCustom`
  - `targetDurationSec`
  - `shootPlanned`
  - `shootEnvironment`
  - `coreMaterial`
- backend는 `coreMaterial`을 해석하지 않고 raw source constraint로 저장한다.
- 자유서술 선분류는 `bukae-ai` LLM classifier가 `source_prefill`로 생성하며, planning / generation bridge는 이 `source_prefill`을 보조 context로 함께 읽을 수 있어야 한다.
- 분석 요약 handoff와 idea seed 영역은 현재 intake 화면에서 제거된 상태다.
- `agent-test-chat`은 `canonicalSlotState`를 그대로 보여주며, revise 요청이 들어오면 `reopened_slots`와 `requested_values`를 함께 표시해야 한다.
- `agent-test-guide`는 `productionSurface.revision_focus`를 읽어 다시 열린 슬롯, scene/script 재작성 포인트, 권장 요청값을 보여줘야 한다.
- MVP guide 화면에서는 브리프 수정 선택지를 노출하지 않는다. 생성 결과 수정 루프는 후속 버전에서 별도 UX로 다룬다.
