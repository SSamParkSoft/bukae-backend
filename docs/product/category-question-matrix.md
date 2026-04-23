# Category Question Matrix

Owner: `bukae-backend`
Role: frontend/API-facing product index

## 목적

이 문서는 PT1 카테고리 문서의 진입점이다.

상세 질문 기준, 슬롯 충분성, form 질문 정책은 각 카테고리 문서를 canonical로 본다. MVP에서는 `PRODUCT_PROMOTION`만 출시 기준으로 고정한다.

## MVP 정책

- PT1은 `추천 기획안 선택 화면`이 아니라 `부족 슬롯 질문 캔버스`다.
- MVP에서는 `PRODUCT_PROMOTION`만 우선 구현한다.
- 다른 카테고리는 추후 확장 대상이며, 필요하면 상품홍보 fast profile로 fallback 할 수 있다.
- 한 화면에는 기본 4개, 최대 6개 질문 카드를 노출할 수 있다.
- 질문 생성은 LLM 기반으로 수행하되, 질문 fallback은 허용한다.
- frontend는 질문을 생성하지 않고 내려온 contract를 그대로 렌더링한다.

## Canonical Category Docs

- `PRODUCT_PROMOTION`
  - canonical doc: `docs/product/categories/product-promotion-pt1.md`
  - MVP 출시 기준 카테고리
- `REVIEW`
  - status: planned
- `TUTORIAL`
  - status: planned
- `VLOG`
  - status: planned
- `PERSONAL_BRANDING`
  - status: planned
- `VENUE_PROMOTION`
  - status: planned
- `ENTERTAINMENT`
  - status: planned

## 공통 질문 카드 Contract

모든 PT1 질문 카드는 아래 field를 가져야 한다.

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
- `question`은 완전한 문장이다.
- `referenceInsight`는 벤치마크 근거를 설명한다.
- `responseType=form`이면 `fields`가 비어 있으면 안 된다.

## 확장 규칙

새 카테고리를 추가할 때는 아래를 먼저 만든다.

1. `docs/product/categories/<category>-pt1.md`
2. PT1 필수 슬롯
3. `DRAFTABLE` 기준
4. form 질문 필요 조건
5. 질문 우선순위
6. frontend/API contract 반영

카테고리 상세 기준을 이 문서에 다시 길게 복제하지 않는다.
