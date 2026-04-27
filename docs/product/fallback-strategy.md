# Fallback Strategy

## 목적

OCR이나 STT가 실패해도 backend는 실패 surface와 질문 흐름을 안정적으로 유지해야 한다.

## fallback 단계

- PT1 질문 생성 응답이 일부 target slot을 누락
  - LLM이 반환한 유효 질문은 유지한다.
  - 누락 slot만 `PRODUCT_PROMOTION_FALLBACK_QUESTIONS`에서 가져와 `source=fallback` 질문으로 보강한다.
  - 이 fallback은 질문 surface 복구 전용이며, slot 점수나 충분성 판단에는 사용하지 않는다.
- OCR 실패
  - visual + audio 중심 분석으로 전환
- STT 실패
  - OCR + visual 중심 분석으로 전환
- OCR/STT 모두 약함
  - 비언어적 구조 분석 중심으로 전환

## backend 관점 체크포인트

- fallback 모드가 failure surface 및 projection에 반영돼야 한다.
- planning 화면 질문이 남은 신호와 맞는 설명을 보여야 한다.
- generation 화면의 근거 설명이 fallback 모드와 모순되지 않아야 한다.
- PT1 LLM 호출 자체 실패, timeout, 텍스트 분류 실패는 안전 질문으로 덮지 않는다. 이 경우 activity 실패와 failure surface를 남겨 운영자가 원인을 볼 수 있어야 한다.
- PT1 fallback 질문이 섞인 경우 frontend는 일반 질문과 동일하게 렌더링하되, QA/로그에서는 `source=fallback`으로 LLM 누락을 추적한다.
