# Frontend API Contract

이 문서는 프론트가 project runtime API를 붙일 때 우선 읽어야 하는 화면 계약이다.
세부 필드 설명은 Swagger의 `Project - Planning`, `Project - Brief`, `Project - Generation` tag를 canonical로 본다.

## 전체 단계

1. `POST /api/v1/projects/{projectId}/benchmark`
2. `GET /api/v1/projects/{projectId}/benchmark-analysis`
3. `GET /api/v1/projects/{projectId}/planning`
4. `POST /api/v1/projects/{projectId}/planning/messages`
5. `GET /api/v1/projects/{projectId}/briefs`
6. `POST /api/v1/projects/{projectId}/briefs/{briefVersionId}/approve`
7. `POST /api/v1/projects/{projectId}/generations`
8. `GET /api/v1/projects/{projectId}/generations/{generationRequestId}`

## OAuth 로그인

OAuth 성공 리다이렉트는 기본적으로 URL query에 access token을 싣지 않는다.
서버는 성공 시 `refresh_token`을 `HttpOnly`, `Path=/` cookie로 내려주고, 프론트는 리다이렉트 페이지 진입 후 credential 포함 요청으로 access token을 재발급받는다.
기본 cookie 정책은 `SameSite=Lax`다. `localhost` 프론트에서 운영 API를 붙이는 것처럼 cross-site refresh가 필요한 환경은 `APP_COOKIE_SAME_SITE=None`, `APP_COOKIE_SECURE=true`로 실행한다.

프론트 처리 기준:

- OAuth redirect page는 `window.location.search`의 `accessToken`에 의존하지 않는다.
- 성공 리다이렉트 후 `POST /api/v1/auth/refresh`를 `credentials: "include"`로 호출한다.
- refresh 성공 응답의 access token을 기존 클라이언트 저장/인증 흐름에 연결한다. 새 refresh token은 서버가 `Set-Cookie`로 갱신한다.
- 실패 시 로그인 화면으로 돌리고, URL에 남은 `error` query가 있으면 사용자 안내에 사용한다.

운영 호환 플래그:

- `APP_OAUTH_ACCESS_TOKEN_QUERY_ENABLED=false`가 기본값이다.
- 구 프론트 호환이 급하면 GitHub Secret 또는 실행 환경에서 `APP_OAUTH_ACCESS_TOKEN_QUERY_ENABLED=true`로 임시 복구할 수 있다.
- 이 플래그는 임시 호환 장치이며 장기 기본값은 cookie refresh flow다.
- localhost 프론트 테스트는 URL 토큰을 되살리지 말고 `APP_COOKIE_SAME_SITE=None`, `APP_COOKIE_SECURE=true` cookie 정책을 사용한다.

## Benchmark 화면

`POST /benchmark`는 benchmark URL을 제출하고 분석을 시작한다.

같은 `normalizedSourceUrl`의 완료된 분석이 있고, backend의 현재 benchmark `analysisVersion`과 7일 TTL 조건까지 맞으면 backend가 기존 분석 결과를 project별 새 analysis row로 복제한다.
이 경우 Temporal AI 분석 signal을 새로 보내지 않고 응답의 `submissionStatus=COMPLETED`, `projectStatus=INTAKE_READY`, `currentStep=INTAKE_FORM`으로 바로 수렴할 수 있다.

프론트 처리 기준:

- `submissionStatus=ANALYZING` 또는 `projectStatus=BENCHMARK_ANALYZING`: analysis 화면에서 polling 유지
- `submissionStatus=COMPLETED` 또는 `currentStep=INTAKE_FORM`: `GET /benchmark-analysis`를 조회한 뒤 결과 화면 또는 intake 화면으로 이동 가능
- 대기 화면 ETA는 정확한 countdown이 아니라 `submittedAt` 기준 경과 시간과 단계 안내로 표시한다.

## Planning 화면

프론트가 우선 믿을 top-level field:

- `planningStatus`
- `planningMode`
- `clarifyingQuestions`
- `planningSurface`
- `planningArtifacts`
- `readyForApproval`
- `failure`
- `projectStatus`
- `currentStep`

`POST /planning/messages`는 비동기 workflow signal을 큐잉한다.
응답은 pending surface일 수 있으므로 다음 질문이나 finalize 완료 여부는 `GET /planning` polling으로 확정한다.
`GET /planning`은 planning 단계에서 실패한 프로젝트도 200으로 `failure` surface를 반환한다.
단, 실패한 non-retryable 프로젝트의 `POST /planning/messages`, `POST /planning/refresh-options`는 상태 복구 API가 아니므로 차단된다.

중복 제출 처리:

- backend는 workflow outbox 단계에서 runtime `attemptId`와 command dedupe identity를 분리한다.
- 같은 planning message 또는 refresh command가 네트워크 재시도 등으로 중복 큐잉되면 기존 outbox row를 재사용할 수 있다.
- 같은 mutating command가 이미 처리 중이면 backend는 새 domain row를 만들지 않고 현재 pending/approved/in-progress 응답을 반환할 수 있다.
- 완전히 동시에 들어온 동일 mutating command는 첫 요청 커밋 전까지 `429 TOO_MANY_REQUESTS`로 차단될 수 있다.
- 프론트는 `attemptId`를 생성하지 않는다.
- 향후 `Idempotency-Key` header를 붙일 수 있지만 현재 필수 계약은 아니다.

Polling 종료 기준:

- PT1/PT2 질문 표시: `clarifyingQuestions.length > 0`
- PT2 finalize 가능: `clarifyingQuestions.length === 0` 그리고 `planningSurface.ready_to_finalize === true`
- 최종 기획안 생성 완료: `readyForApproval === true` 또는 `planningStatus === "READY_FOR_APPROVAL"`
- 장애 표시: `failure != null`

질문 렌더링 기준:

- `planningMode=pt1_fast`: `clarifyingQuestions` 전체가 PT1 질문 배치다. 폼/선택형 카드를 모두 렌더링하고 답변은 `messageType=slot_answer`, `payload.answer_source=planning_pt1`로 저장한다.
- `planningMode=revise` 또는 `detail_interview`: `clarifyingQuestions[0]`만 현재 PT2 질문이다. 답변 후 polling 결과로 다음 `clarifyingQuestions[0]`를 교체한다.
- `messages[].payload.event_type=pt1_question_batch`: assistant transcript에 남은 PT1 질문 배치 안내다. 화면의 실제 PT1 질문 목록은 `clarifyingQuestions`를 기준으로 한다.
- `messages[].payload.event_type=pt2_question`: assistant transcript에 남은 PT2 단일 질문이다. 중복 렌더링을 피하려면 `clarifyingQuestions[0].questionId`와 같은 message payload는 하나만 보여준다.

채팅 transcript는 `messages`에서 아래 control message를 숨긴다.

- `slot_answer`
- `planning_workspace_entered`
- `finalize_planning`
- `refresh_request`
- `system_summary`
- `planning_summary`
- `candidate_angles`

## PT1 답변 제출

```json
{
  "message": "청소 시간이 부족한 1인가구",
  "messageType": "slot_answer",
  "payload": {
    "answer_source": "planning_pt1",
    "question_id": "q_target_audience",
    "slot_key": "target_audience",
    "selected_option_id": "a",
    "selected_option_label": "청소 시간이 부족한 1인가구",
    "selected_option_value": "청소 시간이 부족한 1인가구"
  }
}
```

폼 질문은 `payload.field_values`에 form field 값을 담는다.

## PT2 진입/답변

PT2 진입:

```json
{
  "message": "AI 기획 pt.1 질문 답변을 마치고 pt.2 대화 단계로 진입합니다.",
  "messageType": "planning_workspace_entered",
  "payload": {
    "event_type": "planning_workspace_entered",
    "answer_source": "planning_pt1",
    "planning_session_id": "uuid",
    "answered_question_ids": ["q_core_subject"],
    "answered_count": 8,
    "selected_angle_id": null
  }
}
```

PT2 답변:

```json
{
  "message": "반려동물 털 흡입 전후 장면을 촬영할 수 있어요.",
  "messageType": "free_text",
  "payload": {
    "event_type": "pt2_answer",
    "answer_source": "planning_pt2",
    "planning_session_id": "uuid",
    "question_id": "q_proof_source",
    "slot_key": "proof_source",
    "question_text": "반려동물 털을 흡입하는 전후 비교 장면을 촬영할 수 있나요?",
    "reference_insight": "근거 장면이 있어야 광고처럼 보이지 않습니다.",
    "reason_why_asked": "촬영가이드의 증명 컷과 스크립트 근거 문장에 사용됩니다.",
    "raw_answer": "반려동물 털 흡입 전후 장면을 촬영할 수 있어요."
  }
}
```

PT2 답변의 점수/충분성 평가는 프론트나 backend rule이 아니라 AI worker의 LLM readiness evaluator가 수행한다.
프론트는 짧은 답변(`네 가능`, `흡입 테스트`)도 LLM이 질문 맥락과 함께 평가할 수 있도록 `question_text`와 `raw_answer`를 함께 보낸다.

## Finalize

PT2가 충분하면 아래 메시지를 보낸다.

```json
{
  "message": "수집된 PT1/PT2 정보를 바탕으로 최종 기획안 생성을 시작합니다.",
  "messageType": "finalize_planning",
  "payload": {
    "event_type": "finalize_planning",
    "planning_session_id": "uuid"
  }
}
```

`finalize_planning`은 guide/script artifact를 만들지 않는다.
이 단계는 승인 가능한 브리프와 generation blueprint만 만든다.

## Final Planning 화면

`GET /planning`이 `readyForApproval=true`가 되면:

1. `GET /api/v1/projects/{projectId}/briefs`
2. 최신 `status=APPROVED` 또는 `REVIEW_READY` final planning 선택
3. `GET /api/v1/projects/{projectId}/briefs/{briefVersionId}`

MVP에서는 사용자에게 별도 승인 UI를 노출하지 않는다.
정상 신규 흐름은 finalize persistence 시 내부 승인되어 `APPROVED`가 되며,
과거 `REVIEW_READY` 상태 데이터는 generation 진입 시 서버가 내부 승인 처리한다.

수정 요청:

- `POST /api/v1/projects/{projectId}/briefs/{briefVersionId}/revise`
- 응답은 source brief detail이다.
- 이후 화면은 planning으로 돌아가고 `GET /planning` polling으로 새 질문/상태를 본다.

## Generation 화면

최종 기획안 생성 후:

```http
POST /api/v1/projects/{projectId}/generations
```

request body를 생략하면 active brief 기준으로 `generationMode=single`, `variantCount=1`로 시작한다.

응답의 `generationRequestId`를 저장하고 아래 API를 polling한다.

```http
GET /api/v1/projects/{projectId}/generations/{generationRequestId}
```

Polling 종료 기준:

- 완료: `generationStatus === "COMPLETED"`
- 장애: `failure != null` 또는 `generationStatus === "FAILED"`

완료 후 화면 렌더링 우선순위:

1. `guidePreview`
2. `scriptPreview`
3. `generationQualityReview`
4. `variantBundle`
5. `artifacts`

원문 artifact 조회:

```http
GET /api/v1/projects/{projectId}/generations/{generationRequestId}/artifacts/GUIDE_JSON
GET /api/v1/projects/{projectId}/generations/{generationRequestId}/artifacts/SCRIPT_MD
```

현재 `GUIDE_JSON`은 JSON으로 내려오고, `SCRIPT_MD`는 markdown text로 내려온다.
프론트 화면 구성은 가능한 한 `GenerationResponse`의 preview surface를 우선 사용한다.

## Failure Surface

`failure`가 있으면 공통 장애 UI를 사용한다.

- `summary`: 사용자에게 보여줄 요약
- `retryable`: 재시도 버튼 노출 여부
- `suggestedAction`: 버튼/안내 문구
- `source`: 장애가 발생한 runtime source
- `code`, `message`: 디버그/문의용

polling 규칙:

1. stage action 이후 조회 API를 polling한다.
2. `failure == null`이면 계속 polling한다.
3. `failure != null`이면 polling을 멈춘다.
4. `failure.retryable == true`이면 stage별 retry action을 보여준다.
5. retry action이 200을 반환하면 stale failure는 clear된 것으로 보고 다시 polling한다.

retry action:

```http
POST /api/v1/projects/{projectId}/planning/retry
POST /api/v1/projects/{projectId}/generations
```

- `planning/retry`: PT1/planning failure 재시도. 요청 body 없음.
- `generations`: generation failure 재시도. 새 `generationRequestId`가 반환되므로 이후 새 id를 polling한다.
- non-retryable failure에서는 retry API를 호출하지 않는다.

retry attempt id는 backend/AI worker 내부 계약이다. 프론트는 `attemptId`를 생성하거나 전달하지 않는다.
retry API가 200을 반환하면 기존 failure는 clear된 것으로 보고 같은 조회 API polling을 재개한다.
늦게 도착한 이전 attempt callback은 backend에서 stale callback으로 무시된다.

## 통합 History

인증된 사용자의 완료 Project와 진행 중·완료·실패·만료 Reference 분석을 하나의 전역 페이지로 조회한다.
기존 Project 전용 history와 Reference history endpoint는 호환성을 위해 유지한다.

```http
GET /api/v1/history?page=0&size=5&platform=YOUTUBE&sort=NEWEST
```

- `page`: 0-based, 기본값 `0`
- `size`: `1..20`, 기본값 `5`
- `platform`: 선택값 `INSTAGRAM|YOUTUBE|TIKTOK`; 생략하면 전체 플랫폼
- `sort`: `NEWEST|OLDEST`, 기본값 `NEWEST`
- 모든 필터·정렬·페이지 계산은 Project와 Reference를 합친 결과에 한 번 적용한다.
- 같은 `occurredAt`에서는 `itemType ASC`, `itemId ASC`를 tie-breaker로 사용한다.

응답 item은 `itemType=PROJECT|REFERENCE` discriminator를 가진다.

- `PROJECT`: `project` 안에 기존 `ProjectHistoryItemResponse`의 모든 표시 필드를 유지한다.
  `project.generationRequestId`는 필수 UUID이며 Frontend는
  `/shooting-guide?projectId={projectId}&generationRequestId={generationRequestId}&mode=history`로 이동한다.
- `REFERENCE`: `reference.referenceAnalysisId`, `sourceId`, nullable title, platform, platformVideoId,
  status, failure, createdAt, updatedAt, categoryIds를 제공하며 Frontend는
  `/reference?referenceAnalysisId={referenceAnalysisId}`로 이동한다.
- transport에는 Frontend navigation `href`를 넣지 않는다.
- Reference category join은 서버에서 `DISTINCT` UUID 배열로 집계하므로 category 수에 따라 item/count/page가 중복되지 않는다.
- Reference status는 `QUEUED|METADATA_PENDING|ANALYZING|PERSISTING|COMPLETED|FAILED|EXPIRED`를 그대로 전달한다.
- `GET /api/v1/history?includeMetadata=true`의 `REFERENCE` 항목은 optional `reference.sourceMetadata`를 제공한다. `ReferenceSourceMetadataSummary`와 같은 수집 시점·카운터 요약이며 원본 caption/comments는 포함하지 않는다. 실제 0은 유지하고, 구형 snapshot 부재·invalid snapshot·`includeMetadata=false`는 필드를 생략한다. 기존 필터·정렬·페이지 의미는 유지한다.
- 통합 history 응답 envelope는 `items`, `page`, `size`, `hasPrevious`, `hasNext`를 포함한다. `totalElements`, `totalPages`는 제공하지 않으며, 다음 페이지 존재 여부만 추가 후보 1개로 확인한다. 개별 history API의 페이지 계약은 유지한다.

## 레퍼런스 오류 opt-in — `errorContract=v2`

다음 API에 정확한 query `errorContract=v2`를 지정하면 새 오류 표시 계약을 사용한다.

- `POST /api/v1/reference-analyses`, `GET /api/v1/reference-analyses/{referenceAnalysisId}`
- `GET /api/v1/reference-analyses` (기존 목록에는 failure 필드가 없어 응답 필드 변경 없음)
- `POST /api/v1/reference-ideations`, `GET /api/v1/reference-ideations/{referenceIdeationId}`, `GET /api/v1/reference-ideations`
- `GET /api/v1/history` (기존 raw enum `reference.failure`/`common.failure` 형태 유지)

query 생략 또는 다른 값은 기존 field set, 코드 집합과 `retryable=false`를 그대로 유지한다.
새 저장 enum `KOREAN_NARRATIVE_REQUIRED`, `MODEL_OUTPUT_INVALID`, `PROVIDER_TEMPORARY_ERROR`는
기본 상세/create에서 `INTERNAL`, 기본 통합 history에서도 기존 `INTERNAL` enum으로 축약한다.
기획은 기본 응답에서 기존 generic `INTERNAL` failure를 유지한다. schemaVersion은 바뀌지 않는다.
동일 키 동시 생성 요청의 admission 결과를 공유해도 공개 계약은 각 요청의 query에 따라 별도로 투영한다.

opt-in 상세/create/기획 목록의 `failure`는 기존 `{code,message,retryable}` 형태를 유지하고 저장된 코드를 보존한다.
`DURATION_CONTRACT_INVALID`의 공개 코드는 기존 개별 계약과 같은 `REFERENCE_DURATION_CONTRACT_INVALID`다.
`KOREAN_NARRATIVE_REQUIRED`, `MODEL_OUTPUT_INVALID`, `PROVIDER_TEMPORARY_ERROR`, `PROVIDER_RATE_LIMITED`에만
`retryable=true`다. 이는 사용자의 동일 입력 새 실행 가능성을 뜻하며 Temporal 자동 retry나 접수 승인이 아니다.
나머지 입력/source/기간 만료/저장/정리/내부 실패는 false이며 과거 `INTERNAL` 원인을 추정하지 않는다.
공개 message는 한국어 안전 문구로 생성하며 provider 예외 원문을 노출하지 않는다.
통합 history는 기존 failure enum을 그대로 확장하고 별도 retryable/message 필드를 추가하지 않는다.

`GET /api/v1/reference-analyses/{referenceAnalysisId}?errorContract=v2`에만 `categoryIds: UUID[]`를 추가한다.
분류 없음은 빈 배열이며 기본 상세에는 null key도 추가하지 않는다. 생성 응답에는 categoryIds를 추가하지 않는다.
개별 재실행은 원래 sourceUrl/title/memo/categoryIds로 기존 create POST와 새 Idempotency-Key를 사용한다.
기획은 기존 순서의 두 `{sourceId,referenceAnalysisId}`를 재사용한다. 전송 결과가 불명확하면 같은 key와 payload를 유지한다.
전용 retry API/DB 필드/backfill 없이 기존 권한·요금제·슬롯·멱등성 검사를 다시 적용한다.

## 레퍼런스 기반 기획 — reference-ideation.v1

서버 선행 계약이다. 실제 AI/Backend 배포 및 완료 응답 검증 후 프론트가 구현한다. 기존 `/api/v1/history/common` 상세에 신규 결과를 섞지 않는다. 통합 `GET /api/v1/history`는 신규 행에만 `common.contractVersion: "reference-ideation.v1"`을 추가하여 새 상세 경로로 연결한다. 과거 결과 변환·신규 결과용 구버전 renderer는 제공하지 않는다.

구버전 `POST /api/v1/history/common`은 제거됐다. 기존 결과의 GET/history 조회와 DB 행은 유지하며, 신규 생성은 아래 endpoint만 사용한다.

- `POST /api/v1/reference-ideations`: 인증과 `Idempotency-Key` 필수, HTTP `202`. 본문은 `sources`만 허용하며 `{sourceId,referenceAnalysisId}` 두 객체를 선택 순서대로 전달한다. 소유한 완료 개별 분석만 선택한다. 제목·프로필·타깃 등 추가 필드는 거부한다.
- `GET /api/v1/reference-ideations/{referenceIdeationId}`: HTTP `200`. 타 사용자 또는 없는 결과는 `404`다.
- `GET /api/v1/reference-ideations?limit=20&offset=0`: limit `1..100`, offset `>=0`; 최신 생성 시각 및 ID 내림차순. 소유한 신규 버전만 반환한다.
- `POST /api/v1/reference-ideations/{commonAnalysisId}/artifacts/use`: `Idempotency-Key`와 `{artifactType: "PROMPT" | "REPORT"}`로 기능 권한을 검사하고 이용을 기록한다. [이용 요청·응답·오류 계약](../api/reference-ideation-artifact-use.md)을 따르며 성공 이후 프롬프트 복사/PDF 생성을 실행한다.

create/detail 응답은 `schemaVersion=reference-ideation-response.v1`과 `referenceIdeationId`, `sourceIds`, `sources`, `status`, `failure`, `result`, `promptAvailable`, `reportAvailable`, `createdAt`, `updatedAt`를 모두 포함한다. 두 availability 필드는 현재 Pro 또는 해당 리소스의 지속 권한을 반영한다. `sources`는 선택 순서의 두 항목이며 `sourceId`, `referenceAnalysisId`, nullable `platform`, `platformVideoId`, `sourceUrl`, `thumbnailUrl`을 제공한다. 식별자는 서버 소유이며 프론트가 재생성하지 않는다.

목록 envelope는 `schemaVersion=reference-ideation-history.v1`, `items`(위 응답), `limit`, `offset`, `hasMore`다. 상세 분석 본문은 포함하지 않는다.

- 진행 상태: `QUEUED`, `ANALYZING`, `PERSISTING`. 종료 상태: `COMPLETED`, `FAILED`, `EXPIRED`.
- `COMPLETED`만 `result` 객체를 제공하며 나머지는 null이다. `failure`는 기존 `{code,message,retryable}` 형식 또는 null이다.
- result 버전은 `reference-ideation.v1`; `ideas`는 정확히 네 개다. type 순서는 `TOPIC_STYLE_TRANSFER`, `TOPIC_STYLE_TRANSFER`, `FRAMEWORK_APPLICATION`, `FORMAT_CREATION`이다.
- 앞의 두 결과는 `topicSourceId`/`styleSourceId`로 서로 반대 방향의 주제·구조 결합을 식별한다. type 문자열에 A/B나 화면 표시명을 포함하지 않는다.
- 3번은 공통 프레임워크의 새 소재 적용, 4번은 공통 원리에서 새 포맷 창작이다. 단편·시리즈 여부로 둘을 구분하지 않는다.
- 설명·예시는 구조화된 서술 필드다. 문단·개행을 유지하며 Markdown 소제목을 파싱해서 필드를 추출하지 않는다. 클릭 근거 연결과 개인 에이전트용 프롬프트 생성 API는 이번 범위 밖이다.

필드별 closed schema 및 정상·진행·실패·오류 예시는 [public fixture bundle](../../api-server/src/test/resources/contracts/reference-ideation-public-v1/manifest.json)을 기준으로 소비한다. AI 내부 활동 envelope를 프론트 응답으로 사용하지 않는다. 실행/실패/배포 게이트는 [AI Backend Contracts](../architecture/ai-backend-contracts.md)를 참조한다.
