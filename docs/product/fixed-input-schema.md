# Fixed Input Schema

## 목적

고정 입력은 대화형 인터뷰 전에 반드시 수집해야 하는 초기 제약조건이다. backend는 이 값을 저장하고 workflow 라우팅에 사용한다.

## stage 의미

- 고정 입력 단계는 빈 폼 작성이 아니라 `analysis -> planning setup` handoff다.
- 사용자는 benchmark 분석 결과를 먼저 읽고, 그 다음 intake에서 아래 제약조건을 잠근다.
- UI는 자유 텍스트보다 선택형 버튼 / 칩 / 셀렉트를 우선해야 한다.
- 현재 하네스 UI는 상품홍보 MVP 기준으로 자유서술 `coreMaterial`을 intake에서 직접 받는다.
- `coreMaterial`에는 상품 정보, 보유 소스, 촬영 가능 장면, 근거 메모가 함께 들어올 수 있다.

## 필수 입력

- 카테고리
  - backend canonical enum
    - `PRODUCT_PROMOTION`
    - `REVIEW`
    - `TUTORIAL`
    - `VLOG`
    - `PERSONAL_BRANDING`
    - `VENUE_PROMOTION`
    - `ENTERTAINMENT`
  - 사용자 라벨 예시
    - 상품 홍보형
    - 후기/리뷰형
    - 정보 전달형 / 튜토리얼형
    - 브이로그형
    - 자기서사형
    - 공간/이벤트 홍보형
    - 챌린지/밈 활용형
  - AI runtime은 legacy alias를 정규화해 사용할 수 있다.
    - `TUTORIAL` -> `INFORMATION_TUTORIAL`
    - `VLOG` -> `DAILY_VLOG`
    - `VENUE_PROMOTION` -> `EVENT_PROMOTION`
- 얼굴 노출 여부
  - canonical value
    - `face-cam`
    - `part-shot`
    - `voiceover`
    - `no-face`
- 목표 영상 길이
  - canonical bucket
    - `15`
    - `30`
    - `45`
    - `60`
- 촬영 환경
  - 값은 planning과 generation에서 현실적인 장면 제약을 잡는 canonical 기준으로 사용한다.
  - `shootPlanned`와 함께 저장되며, `shootPlanned=true`일 때 필수 입력으로 본다.
- 핵심 영상 소스
  - `coreMaterial`
  - 예: 앱 화면 녹화, 실제 사용 장면, 보유한 사진/영상, 인터뷰 클립, 제품 패키지 컷

## 현재 구현 메모

- intake 화면은 현재 분석 요약 카드를 다시 보여주지 않는다.
- intake 화면은 현재 아래 값을 수집한다.
  - `category`
  - `categoryPreset` / `categoryCustom`
  - `faceExposurePlan` / `faceExposureCustom`
  - `targetDurationSec`
  - `shootPlanned`
  - `shootEnvironment`
  - `coreMaterial`
- 플랫폼 선택과 별도 아이디어 seed 필드는 현재 UI에서 직접 받지 않는다.

## backend 관점 체크포인트

- 입력은 projection에 저장돼야 한다.
- planning 조회 시 고정 입력이 질문 템플릿 선택에 반영돼야 한다.
- generation 조회 시 고정 입력 제약이 산출물 설명과 모순되지 않아야 한다.
- `coreMaterial`은 planning / generation에서 사용 가능한 source constraint로 해석돼야 한다.

## 현재 API payload 기준

- `category`
  - backend에는 canonical enum이 저장된다.
- `faceExposurePlan`
  - 문자열
  - canonical value는 `face-cam`, `part-shot`, `voiceover`, `no-face`
- `targetDurationSec`
  - 숫자
  - UI는 bucket 선택형으로 보여주고 backend에는 대표 초 값으로 보낸다.
- `shootPlanned`
  - boolean
  - 직접 촬영 예정 여부로 저장된다.
  - `shootEnvironment` 조건부 필수 여부 판단에 사용된다.
- `shootEnvironment`
  - 문자열
  - backend normalized payload와 AI fact sheet의 canonical 촬영 제약이다.
  - `shootPlanned=true`일 때 planning / generation 제약으로 적극 반영한다.
- `coreMaterial`
  - 문자열
  - 사용자가 가진 핵심 소재, 상품 정보, 참고사항, 제약 메모를 함께 담는다.
  - backend는 이 값을 해석하지 않고 raw fixed input / source constraint로 저장한다.
  - 상품홍보 MVP의 자유서술 선분류는 `bukae-ai`의 `pt1_text_field_classifier_prompt` LLM 호출이 담당한다.
  - AI 분류 결과는 `source_prefill.subject_card`, `source_prefill.slot_prefill`로 정규화되어 `canonicalSlotState.source_prefill`과 planning artifacts에 노출된다.
  - planning / generation은 fact sheet 값이 비어 있을 때 `source_prefill`을 fallback context로 사용한다.
  - 분류 실패 시 backend나 AI가 규칙 기반 분류로 대체하지 않고, 부족 슬롯 질문으로 회수한다.
