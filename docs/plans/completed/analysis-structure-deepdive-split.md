# 영상 구조 분석 / 딥다이브 리포트 분리 설계

Status: completed
Completed at: 2026-04-21

## 완료 요약

- 영상 구조 분석 탭은 상위 구조 요약 중심의 7개 섹션으로 정리됐다.
- 씬 단위 편집 포인트, 캡처, OCR/대사 근거는 딥다이브 리포트 탭으로 이동했다.
- `storySegments`, `editingDirections`, `targetAudienceKeywords` 우선 렌더링과 legacy fallback 렌더링을 함께 유지한다.

## 목적

분석 결과 UI에서 `영상 구조 분석` 탭은 빠르게 훑는 상위 구조 요약만 제공하고, 씬 단위 상세 분석과 캡처 기반 근거는 `딥다이브 리포트`로 이동한다. 사용자가 탭을 이동할 때 같은 내용이 반복되거나, 구조 분석 탭이 과도하게 길어지는 문제를 제거한다.

## 최종 정보 구조

### 영상 구조 분석 탭

`영상 구조 분석` 탭에는 아래 7개 섹션만 존재한다.

1. 영상 오버뷰
2. 핵심 타겟층
3. 스토리 전개 구성
4. 편집 및 연출 포인트
5. 바이럴 포인트
6. 현재 트렌드 맥락
7. CTA 전략

이 탭의 역할은 레퍼런스 영상의 큰 구조를 파악하는 것이다. 따라서 씬별 캡처, OCR, 대사 근거, 카메라 문법, 전환 추정 같은 세부 검증 정보는 포함하지 않는다.

### 딥다이브 리포트 탭

`딥다이브 리포트` 탭은 긴 분석, 근거, 씬 단위 상세 정보를 담당한다.

포함 대상은 다음과 같다.

- 딥다이브 리포트 본문
- 상세 브레이크다운
- 씬 단위 편집 포인트 / 구조와 캡처
- 카메라 문법
- 전환 추정
- 자막 힌트
- 내레이션 / 대사
- 이 씬의 포인트
- 왜 먹히는지
- 우리 영상에 가져올 점
- 대사 근거
- OCR 근거
- 근거 출처
- 근거 기반 주장

영상 구조 분석의 7개 섹션과 직접 겹치지 않는 상세 설명, 증거, 캡처 기반 정보는 모두 딥다이브 리포트로 이동한다.

## 현재 구현 상태

현재 `buildStructureAnalysisTab(tab, benchmark)`가 구조 요약과 씬 상세 카드를 동시에 렌더링한다.

관련 파일:

- `bukae-backend/api-server/src/main/resources/static/agent-test-modern-ui.js`

현재 구조 분석 탭 내부 구성:

- `영상 오버뷰`
- `핵심 타겟층`
- `스토리 전개 구성`
- `편집 및 연출 포인트`
- `바이럴 포인트`
- `현재 트렌드 맥락`
- `CTA 전략`
- `씬 단위 편집 포인트 / 구조와 캡처`

문제는 마지막 `씬 단위 편집 포인트 / 구조와 캡처`가 구조 분석 탭에 남아 있다는 점이다. 이 섹션은 사용자가 지정한 최종 구조상 딥다이브 리포트로 이동해야 한다.

## 변경 설계

### 1. 구조 분석 탭 정리

`buildStructureAnalysisTab(tab, benchmark)`에서는 아래 섹션을 제거한다.

```js
<section class="agent-analysis-scene-section">
    <h3>씬 단위 편집 포인트 / 구조와 캡처</h3>
    <div class="agent-scene-list">
        ...
    </div>
</section>
```

단, `스토리 전개 구성`의 타임라인은 유지한다. 이 타임라인은 씬 상세 분석이 아니라 전체 전개 흐름을 요약하는 구조 정보로 본다.

구조 분석 탭에서 허용되는 씬 데이터 사용 범위:

- 장면 시간대
- 장면 역할
- 한 줄 수준의 장면 요약

구조 분석 탭에서 금지되는 씬 데이터 사용 범위:

- 캡처 이미지
- OCR 근거
- 대사 근거
- 카메라 문법
- 전환 추정
- 자막 힌트
- 왜 먹히는지
- 우리 영상에 가져올 점

### 2. 딥다이브 리포트에 씬 상세 섹션 추가

`buildDeepDiveAnalysisTab(benchmark, submission, currentStep)`에 `씬 단위 편집 포인트 / 구조와 캡처` 섹션을 추가한다.

데이터 소스 우선순위:

1. `normalized_analysis_tabs.structure.scenes`
2. `analysisRawPayload.benchmark_breakdown.scenes`
3. `analysisRawPayload.benchmark_breakdown.scene_evidence`

현재 코드에는 이미 `getBenchmarkPairedScenes(benchmark)`와 `renderAnalysisTabSceneCard(scene, evidence, index)`가 있으므로, 새로운 렌더러를 만들지 않고 기존 씬 카드 렌더러를 딥다이브 탭에서 재사용한다.

딥다이브 탭 권장 순서:

1. `딥다이브 리포트` 본문 카드
2. `상세 브레이크다운` 카드 그리드
3. `씬 단위 편집 포인트 / 구조와 캡처`
4. `근거 출처 / 근거 기반 주장`

이 순서는 긴 본문을 먼저 보여주고, 그다음 캡처 기반 씬 분석으로 내려가는 흐름이다.

### 3. 중복 라벨 정리

구조 분석 탭과 딥다이브 탭 사이에 같은 이름의 카드가 반복되면 사용자가 같은 정보를 두 번 보는 것으로 느낀다.

딥다이브 쪽 상세 카드명은 아래처럼 유지하거나 정리한다.

- `훅 브레이크다운`
- `스토리 브레이크다운`
- `편집 브레이크다운`
- `타겟층 해석`
- `트렌드 맥락`
- `바이럴 포인트`

단, 구조 분석 탭의 7개 핵심 섹션과 의미가 완전히 같은 짧은 요약 카드는 딥다이브에서 반복하지 않는다. 딥다이브에서는 반드시 더 긴 해석, 근거, 씬 단위 연결이 있어야 한다.

## 구현 작업 단위

### 작업 1. 구조 분석 탭에서 씬 상세 섹션 제거

대상 함수:

- `buildStructureAnalysisTab(tab, benchmark)`

작업 내용:

- `agent-analysis-scene-section` 렌더링 제거
- `renderAnalysisTabSceneCard(...)` 호출 제거
- `sceneRows`는 `스토리 전개 구성` 타임라인용으로만 유지
- `evidence`는 구조 분석 탭에서 사용하지 않도록 정리 가능

완료 조건:

- 구조 분석 탭에 `씬 단위 편집 포인트 / 구조와 캡처` 문구가 나오지 않는다.
- 구조 분석 탭에 씬 캡처 이미지가 나오지 않는다.
- 구조 분석 탭에는 지정된 7개 섹션만 나온다.

### 작업 2. 딥다이브 리포트에 씬 상세 섹션 추가

대상 함수:

- `buildDeepDiveAnalysisTab(benchmark, submission, currentStep)`

작업 내용:

- `const sceneRows = getBenchmarkPairedScenes(benchmark);` 추가
- `sceneRows.length`가 있으면 `agent-analysis-scene-section`을 딥다이브 탭 내부에 렌더링
- 기존 `renderAnalysisTabSceneCard(scene, evidence, index)` 재사용
- 근거 출처 리스트는 씬 상세 섹션 아래에 유지

완료 조건:

- 딥다이브 리포트 탭에서 `씬 단위 편집 포인트 / 구조와 캡처`가 보인다.
- 딥다이브 리포트 탭에서 캡처 이미지와 OCR/대사 근거가 보인다.
- 기존 씬 카드 스타일을 재사용해 UI 스타일이 깨지지 않는다.

### 작업 3. 테스트 갱신

대상 파일:

- `bukae-backend/tests/ui/agent-test-ui-smoke.spec.mjs`

추가 또는 변경할 검증:

- 구조 분석 탭은 `영상 오버뷰`, `핵심 타겟층`, `스토리 전개 구성`, `편집 및 연출 포인트`, `바이럴 포인트`, `현재 트렌드 맥락`, `CTA 전략`을 포함한다.
- 구조 분석 탭은 `씬 단위 편집 포인트 / 구조와 캡처`를 포함하지 않는다.
- 구조 분석 탭은 `.agent-analysis-scene-tile`을 렌더링하지 않는다.
- 딥다이브 리포트 탭은 `씬 단위 편집 포인트 / 구조와 캡처`를 포함한다.
- 딥다이브 리포트 탭은 `.agent-analysis-scene-tile`을 렌더링한다.

## DTO / 데이터 계약 영향

백엔드 DTO 자체를 즉시 변경할 필요는 없다. 이번 변경은 우선 프론트 렌더링 책임 분리다.

현재 유지 가능한 입력 필드:

- `normalized_analysis_tabs.structure.overview`
- `normalized_analysis_tabs.structure.targetAudience`
- `normalized_analysis_tabs.structure.targetAudienceKeywords`
- `normalized_analysis_tabs.structure.storyStructure`
- `normalized_analysis_tabs.structure.storySegments`
- `normalized_analysis_tabs.structure.editingPoints`
- `normalized_analysis_tabs.structure.editingDirections`
- `normalized_analysis_tabs.structure.viralPoints`
- `normalized_analysis_tabs.structure.viralPointCards`
- `normalized_analysis_tabs.structure.trendContext`
- `normalized_analysis_tabs.structure.ctaStrategy`
- `normalized_analysis_tabs.structure.scenes`
- `analysisRawPayload.benchmark_breakdown.scenes`
- `analysisRawPayload.benchmark_breakdown.scene_evidence`
- `deep_dive.final_deep_dive`
- `deep_dive.intrinsic_analysis`
- `deep_dive.trend_overlay`
- `deep_dive.grounding`

이번 구현에서는 `bukae-ai`가 구조 탭 표시용으로 다음 압축 필드를 추가한다.

- `structure.storySegments`: 연속된 같은 `scene_role`을 병합한 4~6개 수준의 전개 구간
- `structure.editingDirections`: `컷`, `그래픽`, `BGM`, `강조` 4개 고정 항목
- `structure.targetAudienceKeywords`: deep dive Gemini 또는 fallback 분석에서 추출한 타겟층 키워드 칩
- `structure.scenes`: 딥다이브 상세 카드와 하위 호환을 위한 원본 씬 상세

프론트는 `storySegments`, `editingDirections`, `targetAudienceKeywords`를 우선 사용하고, 없는 경우 기존 `scenes`, `editingPoints`, `targetAudience`를 압축해 fallback 렌더링한다. 딥다이브는 기존 데이터와 호환성을 유지하기 위해 `getBenchmarkPairedScenes(benchmark)`를 계속 재사용한다.

## 수용 기준

- 영상 구조 분석 탭은 7개 섹션만 가진다.
- 스토리 전개 구성은 원본 씬 수와 무관하게 압축된 전개 구간을 우선 표시한다.
- 편집 및 연출 포인트는 `컷`, `그래픽`, `BGM`, `강조` 4개 항목만 표시한다.
- 씬 단위 편집 포인트와 캡처는 딥다이브 리포트에서만 보인다.
- 구조 분석 탭과 딥다이브 리포트 탭 사이의 정보 중복이 줄어든다.
- 기존 분석 데이터가 사라지지 않고 위치만 바뀐다.
- 테스트가 구조 분석 탭의 축소와 딥다이브 탭의 상세화 둘 다 검증한다.

## 리스크

- `normalized_analysis_tabs.structure.storySegments`가 없는 과거 payload는 프론트 fallback 병합 로직을 타므로, 백엔드 저장 데이터가 즉시 재분석되지 않아도 화면은 과도하게 길어지지 않는다.
- 딥다이브 데이터가 없는 상태에서도 씬 상세는 `benchmark_breakdown.scenes`와 `scene_evidence`로 렌더링되어야 한다.
- 구조 분석 탭에서 씬 상세를 제거하면 페이지 높이가 줄어든다. 기존 레이아웃의 세로 정렬이 달라질 수 있으므로 UI 스모크에서 주요 탭 전환과 카드 위치를 확인해야 한다.
