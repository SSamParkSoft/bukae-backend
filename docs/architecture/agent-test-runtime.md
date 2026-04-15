# Agent Test Runtime

`agent-test`는 project 흐름을 사람이 직접 점검하는 QA 콘솔이자, 앞으로 에이전트가 검증 시나리오를 실행할 표준 surface다.

## 문서 목적

- 하네스가 `agent-test` 화면에서 어떤 API / projection / failure contract를 검증해야 하는지 정리한다.

## 검증 대상

- 페이지 전환 contract
- API sequence contract
- projection observable contract
- retry / failure contract

## 주요 페이지

- `agent-test.html`
- `agent-test-url.html`
- `agent-test-analysis.html`
- `agent-test-intake.html`
- `agent-test-chat.html`
- `agent-test-guide.html`

## 기대 역할

- URL 입력 -> 분석 -> 고정 입력 -> 슬롯 인터뷰 -> 기획안 승인 -> 산출물 생성 흐름을 실제 API로 재현
- loading / failure / retry 상태를 시각적으로 드러냄
- workflow 결과를 projection/API 기준으로 검증
- `agent-test.html`은 세션/JWT 설정과 함께 현재 project의 benchmark source asset을 정리하는 운영 보조 surface를 제공한다.
- frontend 화면 요구사항은 참고하되, endpoint와 lifecycle은 backend project runtime 기준을 따른다.
- `/analyze`, `/ai-planning`, `/shooting-guide/{analysisId}` 형태의 단순 endpoint는 agent-test canonical 흐름이 아니다.

## UI 레이어 contract

- `agent-test-runtime.js`는 상태 저장, polling, API 액션, draft 조립을 담당한다.
- `agent-test-modern-ui.js`는 최종 페이지 렌더링을 담당한다.
- 두 스크립트가 함께 로드되는 페이지에서는 runtime이 modern-ui 렌더러가 있으면 그쪽으로 위임한다.
- fatal error / missing project 같은 공통 fallback surface도 가능하면 modern-ui 렌더러를 먼저 사용한다.
- hub/url/analysis/chat/guide 같은 페이지별 렌더도 동일한 방식으로 modern-ui를 우선 사용하고, runtime 본문은 fallback renderer로만 남긴다.
- runtime fallback renderer는 상태 확인용 진단 패널 수준만 유지하고, 실제 작업 UI는 modern-ui에서만 확장한다.
- 새 UI 변경은 가능하면 modern-ui에 먼저 반영하고, runtime에는 상태/action helper만 유지한다.

## Benchmark Storage Cleanup

- 시작 페이지의 cleanup surface는 현재 열린 project의 benchmark submission 아래에 업로드된 source asset만 다룬다.
- 조회 API는 `GET /api/v1/projects/{projectId}/storage-assets`를 사용한다.
- 삭제 API는 `DELETE /api/v1/projects/{projectId}/storage-assets`를 사용하고, request body는 `paths: string[]`이다.
- 삭제 허용 범위는 `sources/{benchmarkSubmissionId}/source_video.mp4`, `sources/{benchmarkSubmissionId}/thumbnail.jpg`, `sources/{benchmarkSubmissionId}/source_metadata.json`, `sources/{benchmarkSubmissionId}/scene_captures/scene_###.jpg`로 제한한다.
- Supabase service key는 browser에 노출하지 않는다. UI는 backend API만 호출하고, backend가 서버 환경변수 `SUPABASE_URL`, `SUPABASE_KEY`, `SUPABASE_BUCKET_NAME`으로 Supabase Storage REST API를 호출한다.

## 분석 후 고정 입력 원칙

- `agent-test-analysis`는 benchmark 결과를 먼저 보여주고, 사용자는 그 결과를 읽은 뒤 `agent-test-intake`에서 기획 설정을 시작한다.
- `agent-test-analysis`는 더 이상 category나 reference dimension을 받지 않는다.
- `agent-test-intake`는 빈 intake 폼이 아니라 `analysis -> fixed input` handoff surface다.
- intake는 아래 순서를 지켜야 한다.
  1. 분석 근거 요약 재노출
  2. 필수 고정 입력 잠금
  3. 초기 아이디어 seed 수집
  4. 보조 상품 정보 / 설명 입력
- intake 상단에는 아래 분석 요약이 다시 보여야 한다.
  - `hookSummary`
  - `persuasionStructureSummary`
  - `editPace`
  - `subtitleStyleSummary`
  - `narrationStyleSummary`
  - `adaptableElements`
  - `doNotCopyElements`
- 그 아래에서 planning 전에 잠글 고정 입력을 선택형으로 받는다.
  - category
  - face exposure mode
  - target duration bucket
  - upload platforms
  - shoot environment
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
- 촬영 여부는 별도 질문으로 받지 않고, 촬영 / 제작 환경 텍스트로만 받는다.
- 선택형으로 잠글 수 있는 필드는 textarea보다 위에 와야 하며, 초기 아이디어는 고정 입력 다음에 별도 seed 블록으로 배치한다.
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
- 기본 질문 순서는 아래 필수 슬롯을 따른다.
  1. `hook_point`
  2. `story_direction`
  3. `core_message`
  4. `target_reaction`
  5. `cta_goal`
- 각 질문은 가능하면 분석 근거를 먼저 보여주고, 선택지형 응답을 우선 제시해야 한다.
- 각 질문은 typed contract를 지향한다.
  - `questionId`
  - `slotKey`
  - `title`
  - `referenceInsight`
  - `question`
  - `options`
  - `allowCustom`
- 카테고리에 따라 첫 질문 슬롯은 달라질 수 있다.
  - 자기서사형 / 브이로그형: `hook_point`, `story_direction`, `achievement_point`, `target_reaction`
  - 상품 홍보형 / 리뷰형: `product_proof`, `core_message`, `target_reaction`, `cta_goal`
- 사용자의 답변이 부족하면 같은 슬롯에 대해 최대 2회까지 보완 질문을 허용한다.
- 필수 슬롯이 채워지면 planning은 `READY_FOR_APPROVAL`로 이동할 수 있어야 한다.

## 현재 intake surface 메모

- `agent-test-intake`는 backend canonical category enum을 기준으로 움직이고, 필요하면 UI 라벨만 다르게 보여준다.
- 현재 backend canonical enum
  - `PRODUCT_PROMOTION`
  - `REVIEW`
  - `TUTORIAL`
  - `VLOG`
  - `PERSONAL_BRANDING`
  - `VENUE_PROMOTION`
  - `ENTERTAINMENT`
- target category surface
  - `PRODUCT_PROMOTION`
  - `INFORMATION`
  - `REVIEW`
  - `VLOG`
  - `SELF_NARRATIVE`
  - `CHALLENGE_MEME`
  - `INTERVIEW_TALK`
  - `TUTORIAL`
  - `CUSTOM`
- target surface는 frontend 문서의 카테고리를 수용하기 위한 방향이며, 실제 적용 시 기존 enum과 alias / migration 정책을 먼저 정한다.
- AI runtime은 legacy alias를 정규화해 planning profile로 사용한다.
  - `TUTORIAL` -> `INFORMATION_TUTORIAL`
  - `VLOG` -> `DAILY_VLOG`
  - `VENUE_PROMOTION` -> `EVENT_PROMOTION`
  - `PERSONAL_BRANDING` -> `SELF_NARRATIVE`
  - `ENTERTAINMENT` -> `CHALLENGE_MEME`
- intake 제출 시 아래 고정 입력을 함께 보낸다.
  - `faceExposurePlan`
  - `narrationStyle`
  - `targetDurationSec`
  - `uploadPlatforms`
  - `shootEnvironment`
- 추가 surface 후보
  - `categoryCustom`
  - `faceExposureCustom`
  - `videoLengthCustom`
  - `coreMaterial`
- `shootPlanned`는 legacy nullable field로 남지만 UI에서는 묻지 않는다.
- `shootEnvironment`가 비어 있으면 planning 품질을 위해 고정 입력 단계에서 먼저 채우도록 한다.
- `oneLineIntro`는 현재 UI에서 초기 아이디어 / 만들고 싶은 이야기 seed로 사용한다.
- `agent-test-chat`은 `canonicalSlotState`를 그대로 보여주며, revise 요청이 들어오면 `reopened_slots`와 `requested_values`를 함께 표시해야 한다.
- `agent-test-guide`는 `productionSurface.revision_focus`를 읽어 다시 열린 슬롯, scene/script 재작성 포인트, 권장 요청값을 보여줘야 한다.
- guide 화면에서 사용자가 수정 포인트 버튼을 누르면 `briefRevisionNote`가 자동으로 채워지고, 같은 화면에서 바로 `brief-revise`를 보낸 뒤 chat 화면으로 돌아가 planning 후속 질문을 이어갈 수 있어야 한다.
