# PRODUCT_PROMOTION PT1 MVP Contract

Owner: `bukae-backend`
Role: frontend/API-facing category contract
Status: MVP canonical

## 목적

`PRODUCT_PROMOTION`은 홍보/전환형 PT1 카테고리다.

다른 카테고리도 같은 question contract를 공유하되, category별 prompt variant와 slot profile을 따른다.

PT1의 목적은 상품홍보 촬영가이드 초안을 만들 수 있을 만큼의 핵심 정보를 빠르게 확보하는 것이다. PT1은 상세 기획안 작성 단계가 아니며, PT2 대화형 refinement는 이후 보완 단계로 둔다.

## 입력 전제

프리세팅 단계에서 아래 값이 이미 수집되어 있어야 한다.

- `category`
- `targetDurationSec`
- `faceExposurePlan`
- `shootPlanned`
- `shootEnvironment`
- `coreMaterial`

Spring/backend는 `coreMaterial`을 해석하지 않는다. 원문 저장과 workflow orchestration만 담당한다.

자유서술 해석은 `bukae-ai`의 LLM classifier가 담당하며, 결과는 `source_prefill`로 전달된다.

## PT1 필수 슬롯

PT1이 초안 작성 가능 상태가 되려면 아래 슬롯이 필요하다.

- `core_subject`: 정확히 무엇을 홍보하는가
- `target_audience`: 누구에게 말하는가
- `hook_point`: 초반에 어떤 문제/욕구/장면으로 붙잡을 것인가
- `story_direction`: 레퍼런스 구조를 어떤 흐름으로 적용할 것인가
- `core_message`: 영상이 끝난 뒤 남길 핵심 인식은 무엇인가
- `target_reaction`: 시청자가 어떤 반응을 하게 만들 것인가
- `proof_source`: 믿게 만들 근거/장면/자료는 무엇인가
- `cta_goal`: 보고 나서 어떤 행동을 하게 만들 것인가
- `production_constraints`: 실제 촬영 가능 환경/제약/사용 가능한 소스는 무엇인가

## Draftable 기준

`canonicalSlotState.readiness_level >= DRAFTABLE`을 PT1 완료 기준으로 사용한다.

`PRODUCT_PROMOTION`은 아래 조건을 만족해야 `DRAFTABLE`로 본다.

- `core_subject`는 반드시 충분해야 한다.
- 9개 필수 슬롯 중 핵심 슬롯(`core_subject`, `target_audience`, `hook_point`, `story_direction`, `core_message`, `target_reaction`, `proof_source`, `cta_goal`)이 먼저 채워져야 한다.
- `production_constraints`는 기획 정교화 품질을 끌어올리는 canonical 슬롯으로 함께 수집한다.
- `proof_source`가 비어 있으면 신뢰 기반 촬영가이드 품질이 낮아지므로 follow-up 우선순위를 높인다.
- 답변 개수만으로 완료 판단하지 않는다.

## core_subject 충분성

상품군만 있으면 충분하지 않다.

부족한 예:

- `로봇청소기`
- `청소기`
- `화장품`
- `앱`

초안 가능 예:

- `물걸레 겸용 로봇청소기`
- `OO 브랜드 로봇청소기`
- `OO 로봇청소기 상세페이지 상품`
- `월 9,900원 구독형 수면 관리 앱`

상품군만 식별되면 PT1은 선택지형 질문이 아니라 상품정보 form 카드를 우선 노출한다.

## 상품정보 form 카드

`core_subject`가 빈약하거나 `source_prefill.subject_card.concreteness=generic`이면 아래 field를 가진 `responseType=form` 질문을 노출한다.

- `product_name`: 상품명/모델명
- `product_url`: 상품 URL
- `price_point`: 가격대
- `key_features`: 핵심 기능
- `differentiator`: 차별점
- `proof_material`: 보여줄 수 있는 근거/장면

이미 `source_prefill`에서 일부 값이 식별된 경우 frontend는 해당 field를 미리 채워 보여줄 수 있다.

## 질문 카드 contract

모든 PT1 질문은 아래 field를 가진다.

- `questionId`
- `slotKey`
- `title`
- `referenceInsight`
- `question`
- `responseType`
- `options`
- `allowCustom`
- `fields`
- `submitLabel`
- `required`
- `reasonWhyAsked`

렌더링 원칙:

- `title`은 짧은 카드 카테고리명이다.
- `question`은 사용자에게 보여줄 완전한 문장이다.
- `referenceInsight`는 벤치마크 분석에서 왜 이 질문이 필요한지 설명한다.
- `responseType=form`이면 `fields`가 비어 있으면 안 된다.
- frontend는 질문과 선택지를 생성하지 않고 backend/AI가 내려준 값을 그대로 렌더링한다.

## 질문 우선순위

기본 우선순위:

1. `core_subject`
2. `target_audience`
3. `hook_point`
4. `story_direction`
5. `core_message`
6. `target_reaction`
7. `proof_source`
8. `cta_goal`
9. `production_constraints`

질문 수는 더 이상 6개로 자르지 않는다. 필수 정보가 비어 있으면 필요한 슬롯을 모두 surface할 수 있다.

이미 intake, benchmark compact context, `source_prefill`, 이전 PT1 답변으로 채워진 슬롯은 다시 묻지 않는다.

LLM 질문 생성이 정상 응답을 반환했지만 target slot 일부를 빠뜨리면 AI worker는 누락 slot만 fallback 질문으로 보강한다.

- fallback은 질문 surface 복구 전용이며 readiness/slot score를 규칙으로 올리지 않는다.
- fallback 질문은 `source=fallback`으로 남겨 frontend QA와 운영 로그에서 LLM 누락을 식별한다.
- LLM 호출 실패, timeout, 자유서술 classifier 실패는 fallback으로 숨기지 않고 activity 실패로 남긴다.

## MVP 이후 확장

아래 카테고리는 같은 문서 구조로 확장한다.

- `INFORMATION`
- `REVIEW`
- `TUTORIAL`
- `VLOG`
- `SELF_NARRATIVE`
- `CHALLENGE_MEME`
- `INTERVIEW_TALK`
