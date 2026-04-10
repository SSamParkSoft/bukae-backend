# Fixed Input Schema

## 목적

고정 입력은 대화형 인터뷰 전에 반드시 수집해야 하는 초기 제약조건이다. backend는 이 값을 저장하고 workflow 라우팅에 사용한다.

## 필수 입력

- 카테고리
  - 상품 홍보형
  - 정보 전달형
  - 후기/리뷰형
  - 브이로그형
  - 자기서사형
  - 챌린지/밈 활용형
  - 인터뷰/토크형
  - 튜토리얼형
- 얼굴 노출 여부
- 목표 영상 길이
- 촬영 여부
- 업로드 플랫폼

## 조건부 입력

- 촬영 환경
  - 촬영 여부가 `촬영 예정`일 때만 수집한다.

## backend 관점 체크포인트

- 입력은 projection에 저장돼야 한다.
- planning 조회 시 고정 입력이 질문 템플릿 선택에 반영돼야 한다.
- generation 조회 시 고정 입력 제약이 산출물 설명과 모순되지 않아야 한다.

## 현재 API payload 기준

- `uploadPlatforms`
  - 문자열 배열
  - 예: `["YOUTUBE", "INSTAGRAM"]`
- `shootPlanned`
  - boolean
  - `true`면 촬영 환경이 추가 확인 대상이다.
- `shootEnvironment`
  - 문자열
  - `shootPlanned=true`일 때 전략적 missing field로 본다.
