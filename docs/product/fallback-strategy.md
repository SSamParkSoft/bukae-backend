# Fallback Strategy

## 목적

OCR이나 STT가 실패해도 backend는 실패 surface와 질문 흐름을 안정적으로 유지해야 한다.

## fallback 단계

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
