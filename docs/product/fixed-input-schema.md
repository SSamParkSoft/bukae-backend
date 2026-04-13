# Fixed Input Schema

## 목적

고정 입력은 대화형 인터뷰 전에 반드시 수집해야 하는 초기 제약조건이다. backend는 이 값을 저장하고 workflow 라우팅에 사용한다.

## stage 의미

- 고정 입력 단계는 빈 폼 작성이 아니라 `analysis -> planning setup` handoff다.
- 사용자는 benchmark 분석 결과를 먼저 읽고, 그 근거를 바탕으로 아래 제약조건을 잠근다.
- UI는 자유 텍스트보다 선택형 버튼 / 칩 / 셀렉트를 우선해야 한다.
- 사용자가 이미 가진 아이디어는 고정 입력 다음에 최대한 미리 받아 planning seed로 저장한다.
- 상품 정보나 보조 설명 텍스트는 고정 입력과 초기 아이디어 뒤에 오거나 보조 필드로 밀린다.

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
- 업로드 플랫폼
  - `YOUTUBE`
  - `INSTAGRAM`
  - `TIKTOK`
- 촬영 / 제작 환경
  - 촬영 여부를 따로 묻지 않는다.
  - 사용 가능한 환경이나 소스 조건을 한 번에 받는다.
  - 예: 집, 사무실, 매장, 야외, 차 안, 학교, 화면 녹화, 기존 사진/자료 위주

## analysis handoff에서 다시 보여줄 근거

- `hookSummary`
- `persuasionStructureSummary`
- `editPace`
- `subtitleStyleSummary`
- `narrationStyleSummary`
- `adaptableElements`
- `doNotCopyElements`

고정 입력 단계는 위 근거를 요약 카드로 다시 보여준 뒤 시작해야 한다.

## 초기 아이디어 seed

- 사용자가 이미 아이디어가 있으면 3단계 AI 기획으로 넘어가기 전에 최대한 받는다.
- 이 입력은 챗봇 대화가 아니라 planning seed다.
- 권장 입력
  - 만들고 싶은 이야기 / 아이디어
  - 살리고 싶은 상황, 문제 제기, 반전 포인트
  - 보여주고 싶은 대상
  - 원하는 다음 행동
  - 꼭 넣고 싶은 장면 / 문구
  - 피하고 싶은 방향
- 아이디어가 없는 사용자는 비워둘 수 있어야 한다.

## backend 관점 체크포인트

- 입력은 projection에 저장돼야 한다.
- planning 조회 시 고정 입력이 질문 템플릿 선택에 반영돼야 한다.
- generation 조회 시 고정 입력 제약이 산출물 설명과 모순되지 않아야 한다.
- 초기 아이디어는 planning 첫 질문의 seed로 쓰이며, 상품 설명과 분리해 해석해야 한다.

## 현재 API payload 기준

- `category`
  - backend에는 canonical enum이 저장된다.
- `faceExposurePlan`
  - 문자열
  - canonical value는 `face-cam`, `part-shot`, `voiceover`, `no-face`
- `targetDurationSec`
  - 숫자
  - UI는 bucket 선택형으로 보여주고 backend에는 대표 초 값으로 보낸다.
- `uploadPlatforms`
  - 문자열 배열
  - 예: `["YOUTUBE", "INSTAGRAM"]`
- `shootPlanned`
  - boolean
  - legacy nullable field
  - UI에서는 더 이상 묻지 않는다.
- `shootEnvironment`
  - 문자열
  - 촬영 여부 대신 직접 받는 제작 환경 / 사용 가능 소스 조건이다.
  - 비어 있으면 전략적 missing field로 본다.
- `oneLineIntro`
  - 문자열
  - 현재 UI에서는 초기 아이디어 / 만들고 싶은 이야기 seed로 사용한다.
