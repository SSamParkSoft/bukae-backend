# PT1 Completeness Hardening

Status: active
Started: 2026-04-21
Owner: bukae-backend

## 목적

PT2 고도화 전에, PT1만으로도 상품홍보 초안 작성이 가능한 수준까지 질문/계약/테스트를 고정한다.

상세 제품 기준은 아래 canonical 문서를 따른다.

- product contract: `docs/product/categories/product-promotion-pt1.md`
- runtime contract: `bukae-ai/docs/product/categories/product-promotion-pt1.md`

이 계획 문서는 중복 설명이 아니라 남은 실행 항목만 관리한다.

## 고정된 결정

- MVP 품질 기준 카테고리는 `PRODUCT_PROMOTION` 하나다.
- PT1 기본 surface는 4개, 최대 6개 질문 카드다.
- `core_subject`가 상품군 수준이면 상품정보 form 카드를 우선 띄운다.
- `canonicalSlotState.readiness_level >= DRAFTABLE`을 PT1 완료 기준으로 사용한다.
- `core_subject`는 예외 없이 충분해야 한다.

## 남은 작업

### 계약 / 생성물

- [ ] `clarifyingQuestions` typed field를 docs/generated 문서에 다시 고정한다.
- [ ] runtime contract 문서에 PT1 최소 슬롯 기준 반영 여부를 최종 점검한다.
- [ ] frontend가 `title`과 `question`을 분리 렌더링하도록 계약을 최종 점검한다.
- [ ] form 질문의 `fields[]`만으로 입력 UI를 구성할 수 있게 shape를 최종 점검한다.

### 테스트

- [ ] PT1 질문 fixture를 `PRODUCT_PROMOTION` 기준으로 보강한다.
- [ ] backend test에 `product_name`, `product_url`, `price_point` form 질문 케이스를 추가한다.
- [ ] PT1 완료 버튼이 `readiness_level` 기준으로만 활성화되는지 smoke/test 시나리오를 보강한다.

### 구현 점검

- [ ] `core_subject`가 빈약할 때 form 질문이 실제 우선 surface 되는지 확인한다.
- [ ] `referenceInsight`가 모든 질문 카드에 채워지는지 확인한다.
- [ ] `question`이 완전한 문장으로 내려오는지 확인한다.
- [ ] `proof_source` 부족 시 follow-up 우선순위가 높아지는지 확인한다.

## 완료 기준

- `PRODUCT_PROMOTION` 기준 PT1 질문이 초안 작성에 필요한 핵심 슬롯을 안정적으로 수집한다.
- 질문 shape가 frontend 추측 없이 렌더링 가능하다.
- readiness 기준이 문서, 테스트, runtime에서 같은 의미로 읽힌다.
