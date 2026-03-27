# Worker 테스트/QAQC 보완 계획

## 1. 기준

- 기준일: `2026-03-26`
- 현재 자동 검사 결과:
  - `./venv/bin/python -m pytest -q`
  - 결과: `15`개 테스트 통과

세 패키지 중에서는 구조가 가장 간결하고 테스트도 안정적으로 도는 편이다. 다만 코드 양 대비 테스트 밀도와 품질 게이트는 아직 더 보강할 여지가 있다.

## 2. 지금 테스트가 아쉬운 이유

### 2.1 경고가 이미 하나 보인다

현재 테스트에서 `datetime.utcnow()` deprecation warning이 발생한다.

대상:

- `src/logger.py`

이건 지금 당장 기능 장애는 아니지만, Python 버전 업그레이드 때 불필요한 경고와 유지보수 비용을 만든다.

### 2.2 테스트가 닿지 않는 모듈이 많다

현재 테스트는 아래 축에 집중돼 있다.

1. config
2. dto
3. asset manager
4. ffmpeg executor
5. render pipeline
6. task workflows

반면 아래 영역은 상대적으로 얇거나 비어 있을 가능성이 크다.

1. `services/storage_service.py`
2. `services/notification.py`
3. `services/video_engine.py`
4. `services/motion/*`
5. `services/transitions/*`
6. `services/strategies/*`
7. `celery_app.py`

즉, 현재 테스트가 “핵심 일부는 잘 본다” 수준이지, 전체 운영 경로를 폭넓게 덮는 상태는 아니다.

### 2.3 정적 분석/커버리지 게이트가 없다

현재 저장소 기준으로는 아래가 보이지 않는다.

1. `ruff`
2. `mypy`
3. `pytest-cov`
4. coverage fail threshold

테스트는 통과해도 타입 실수, import 정리, dead code, 단순 스타일 문제를 자동 차단하지 못한다.

## 3. 우선순위 높은 수정 작업

### P1. `datetime.utcnow()` 제거

대상:

- `src/logger.py`

권장 방향:

1. timezone-aware UTC 시각으로 교체
2. 테스트에서 warning이 0이 되도록 확인

완료 기준:

1. pytest 실행 시 deprecation warning이 사라진다.

### P1. 입출력 경계 테스트 보강

우선 추가할 대상:

1. `storage_service.py`
2. `notification.py`
3. `celery_app.py`
4. `video_engine.py`

권장 방향:

1. Supabase 업로드/실패 재시도 mock 테스트
2. Slack/notification 전송 실패 fallback 테스트
3. Celery 설정 로드 검증
4. video engine 오케스트레이션 테스트

완료 기준:

1. 운영에서 자주 깨지는 I/O 경계가 테스트로 고정된다.

### P2. GPU/CPU 전략 분기 테스트 추가

대상:

1. `services/strategies/cpu.py`
2. `services/strategies/gpu.py`
3. 관련 config 분기

권장 방향:

1. GPU 허용 ID 파싱
2. 전략 선택 분기
3. GPU 비가용 fallback

완료 기준:

1. 장비가 달라도 의도된 전략 선택이 테스트로 보장된다.

### P2. motion/transition 렌더링 테스트 보강

대상:

1. `services/motion/*`
2. `services/transitions/*`
3. `services/components/text_overlay.py`
4. `services/components/visual_renderer.py`

권장 방향:

1. 순수 계산 로직은 snapshot/unit test
2. ffmpeg나 PIL 의존부는 mock 기반 integration test

완료 기준:

1. 렌더링 옵션 회귀를 더 빨리 잡을 수 있다.

### P2. coverage 게이트 추가

권장 도구:

1. `pytest-cov`
2. `ruff`
3. `mypy`

권장 기준:

1. core services coverage 하한선 도입
2. warning 없는 pytest 기본 목표 설정

## 4. 추천 실행 순서

1. `logger.py` warning 제거
2. storage/notification/celery_app 테스트 추가
3. strategy 분기 테스트 추가
4. motion/transition/component 테스트 확장
5. lint/type/coverage 게이트 추가

## 5. 완료 판단 기준

아래가 되면 worker 테스트 품질이 충분히 올라간다.

1. pytest가 warning 없이 돈다.
2. 외부 입출력 경계가 mock으로 안정적으로 검증된다.
3. GPU/CPU 분기와 렌더링 회귀가 테스트에서 잡힌다.
4. lint/type/coverage가 CI에서 자동으로 체크된다.

## 6. 한 문장 요약

`worker`는 현재 상태가 가장 안정적이지만, 아직 “작은 핵심 경로 몇 개를 잘 보는 테스트”에 가깝다. 다음 단계는 warning 제거와 함께 I/O 경계, 전략 분기, 렌더링 세부 경로를 더 넓게 덮는 것이다.
