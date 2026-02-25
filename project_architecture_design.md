# 벤치마크 기반 숏폼 자동 편집 시스템 (Bukae Auto-Editor) 아키텍처 및 개발가이드

이 문서는 사용자가 제공한 레퍼런스(벤치마크) 타임라인을 기반으로, "촬영 기획안 자동 생성"부터 "원본 매핑 및 렌더링"까지를 완벽히 에뮬레이트하는 AI 코어 파이프라인 개발을 위한 전체 기술 청사진입니다. AI 모델을 직접 "학습"시키는 구조가 아니라, 특화된 SOTA 비전/음성/텍스트 모델들을 **파이프라인 엔지니어링**으로 연결해 극강의 매칭 정교함을 달성하는 것이 핵심입니다.

---

## 🏗️ 1. 전체 시스템 파이프라인 구조 (4-Engine Architecture)

시스템은 단계별로 역할을 수행하는 4개의 파이프라인 엔진(Engine)과 그 엔진 간의 입출력을 잇는 JSON 스키마로 구성됩니다.

### ⚙️ Engine 1: 벤치마크 디컨스트럭터 (Deconstruct Engine)
성공한 숏폼(벤치마크) 비디오를 시스템에 입력하면, 이를 1초 단위의 뼈대(리듬, 편집점, 시청각 특성)로 완전히 분해하는 파서 엔진입니다.

- **입력:** 벤치마크 영상 URL (YouTube Shorts/TikTok)
- **사용 기술 및 모듈:**
  - `PySceneDetect` (Vision): 픽셀 변화량을 감지해 하드 컷(Hard Cut)과 매치 컷(Match Cut) 타임스탬프 추출. '초당 컷 수' 등을 통해 영상 호흡(템포) 스코어 산출.
  - `RAFT` (Motion Flow): 객체의 옵티컬 플로우를 계산하여 줌인/줌아웃 등 카메라 모션 디텍팅.
  - `EasyOCR` + `VLM`: 자막의 Bounding Box 위치(중앙/하단 고정), 스타일(흰색+검정 테두리, 고딕체), 크기 애니메이션(팝업/스케일 업) 정보 텍스트화.
  - `WhisperX` (Audio): 대본의 발화(Speech) 텍스트 외에도 성우의 '속도(Word per minute)'와 '억양 텐션(Energy)' 등을 추가로 라벨링.
- **출력:** 벤치마크의 편집 시퀀스(호흡/연출 방식)가 정밀하게 분해된 **[Benchmark_Skeleton.json]**

### ⚙️ Engine 2: 가이드 제너레이터 (Guide Fusion Engine)
Engine 1에서 추출한 '벤치마크의 리듬/타임라인'을 그대로 유지한 채, 그 내용물(대본 문구 및 연출 요소)만 사용자가 소싱하려는 '제품 정보'로 치환하여 맞춤 스토리보드로 합성합니다.

- **입력:** `Benchmark_Skeleton.json` + 사용자가 폼으로 기입한 `Target_Product.json` (상품명: 안마기, 소구점: 저소음/파워)
- **사용 기술 및 모듈:**
  - `LLM (Gemini 2.5 Flash / Pro)`: 강력한 언어 추론을 이용하여 2초짜리 문제 제기(Hook) 컷에 안마기 관련 대사를 입히고, 1.2초짜리 해결책 컷에 상품 타이트 샷 코멘트를 작성하는 프롬프트 체이닝.
- **출력:** 사용자가 보고 따라 할 프레임 단위 매뉴얼이자, 추후 자동 편집의 타임라인 설계도가 되는 **[Filming_Guide.json]** (앱/웹 UI로 시각화).

### ⚙️ Engine 3: 원본(Raw) 애널라이저 (Raw Clipper Engine)
사용자가 Engine 2의 가이드를 보고 스마트폰으로 여러 클립(때론 대사를 더듬어 NG컷이 포함된 원본 긴 영상들)을 대충 촬영해 올렸을 때, 가장 또렷하고 좋은 A컷(Best Take)만 발라냅니다.

- **입력:** 사용자가 업로드한 Raw 클립 파일들 (`raw_take1.mp4`, `raw_take2.mp4` 등)
- **사용 기술 및 모듈:**
  - `Voice Activity Detection (VAD)` 및 `Whisper`: 사용자가 말한 대사를 가이드의 필수 키워드와 비교 매칭(Semantic Alignment)하고, 발음이 꼬이거나 오디오 품질이 지나치게 낮은 구간(NG)을 타임스탬프에서 제외.
- **출력:** 최종 편집에 쓰일 수 있는 A컷들의 좌표 리스트 **[Clean_Assets_Timestamp.json]**

### ⚙️ Engine 4: 오토 렌더러 (Semantic Timeline Editor)
가이드북(Engine 2)의 컷별 명세(몇 초인지, 자막 디자인은 뭔지)와 오차 없이, Engine 3에서 선별된 A컷 조각들을 조합하고 렌더링 코덱을 태우는 물리적 합성기입니다.

- **입력:** `Filming_Guide.json` (타임라인 청사진) + `Clean_Assets_Timestamp.json` (원단 소스들) + 사용자 BGM
- **사용 기술 및 모듈:**
  - `FFmpeg-python` & `MoviePy`: 비디오 타임스탬프 슬라이싱, Cross-fade/Hard Cut 연결.
  - VFx 합성 래퍼: Engine 2 가이드에 '디지털 줌(0-1.2초 110% 스케일업)'이 지정되어 있다면 FFmpeg 필터(eval)로 적용.
  - OCR 재귀 적용: 자막 타이밍을 텍스트 BBox 정보에 맞게 Video에 오버레이 렌더링.
- **출력:** 유튜브 쇼츠 포맷 (1080x1920 세로형)으로 즉시 업로드 가능한 최종 영상 **[Final_Shorts.mp4]**

---

## � 1.5 아키텍처 비교: 영상 원본 직접 처리 vs. 모듈 분해 처리 (Trade-offs)

가이드를 생성하고 분석하기 위해 **① Gemini 등 LLM의 Video API에 원본 영상을 통째로 던지는 방식**과 **② 우리가 설계한 모듈(SceneDetect, EasyOCR, Whisper 등)로 뜯어서 JSON화 한 뒤 LLM에 던지는 파이프라인(현재 구조)**의 장단점을 명확하게 계산합니다.

### 🆚 접근 방식 A: 통째로 LLM (Gemini Video API)에 넣기
(Prompt: "이 영상을 분석해서 컷별로 타임라인과 대본, 특징을 JSON으로 줘")

**장점 (Pros):**
1. **개발 속도(Time-to-Market)**: 서버에서 GPU 파이프라인을 구축할 필요가 없으므로 API 하나로 분석 과정(Engine 1) 개발이 즉시 완료됩니다.
2. **높은 문맥적 통찰 (Semantic Understanding)**: "왜 이 타이밍에 이런 표정을 지었는지" 등 시각적 맥락, 인물의 감정 상태나 전반적인 무드를 한 번에 가장 사람답게 이해합니다.

**단점 (Cons):**
1. **시간 정밀도의 한계 (Precision Fail)**: 
   - LLM은 태생적으로 '정확한 소수점 타임스탬프 계산(Math/Physics)'에 매우 취약합니다. (환각 - Hallucination 발생).
   - "2.32초부터 3.45초까지 디지털 줌인입니다"라고 대답하지만 실제 컷은 2.80초에서 잘려 있는 경우가 허다합니다.
   - **치명적 결과:** 이 데이터를 기반으로 Engine 4(자동편집 렌더러)를 구동하면 FFmpeg 시간 프레임이 안 맞아서 비디오와 오디오 싱크가 완전히 틀어지는 대참사가 납니다.
2. **데이터 누락:** 빠른 숏폼(10~20초 안에 화면 30번 전환, 수많은 화려한 애니메이션 자막)을 LLM 하나가 모든 프레임을 빠뜨리지 않고 캐치하여 표출하는 것은 불가능에 가깝습니다.
3. **토큰 비용 (High Cost)**: 프레임 단위로 수많은 이미지(혹은 비디오)를 API에 전송하므로 분석 1건당 막대한 토큰 비용과 긴 API 지연 시간(Latency)이 발생합니다.

### 🆚 접근 방식 B: 모듈형 뜯어보기 (지금 설계한 Engine 1 구조)
(비전/음성 전용 모델들로 수치/텍스트를 완벽히 뽑아서 JSON으로 정규화한 뒤, 해석만 LLM에 위임)

**장점 (Pros):**
1. **절대적인 정밀도 (Frame-level Accuracy)**: 
   - `PySceneDetect`나 `WhisperX`는 영상을 배열 행렬 연산으로 풀기 때문에, 컷팅 지점의 타임스탬프(ex: 1.15초~2.33초)를 프레임 단위로 틀림없이 100% 잡아냅니다.
   - **핵심 이점:** Engine 4(FFmpeg 렌더러)에서 오류 없이 완벽하게 자동 컷편집 매칭이 가능해지는 유일한 기반이 됩니다.
2. **비검열 로우 데이터 획득(Granular Data)**: OCR 위치 좌표 변동량으로 '팝업 애니메이션 0.3초 위치' 같은 초미세 디테일을 코드로 잡아낼 수 있습니다.
3. **LLM 처리 비용 절감**: 영상(Video)이 아니라, 이쁘게 발라낸 텍스트(JSON)만 LLM에게 보내서 추론(가이드라인 합성 결합)만 시키므로 API 단가와 처리 속도에서 압도적 우위를 점합니다.
4. **모듈 교체의 용이성**: 오디오 분리 모델의 성능이 떨어지면, LLM 파이프라인은 유지한 채 음성 인식 패키지만 교체하면 됩니다(유연한 엔지니어링 생태계).

**단점 (Cons):**
1. **높은 개발 난이도 & 유지보수**: Python 스크립트로 분산 처리 워커, GPU 최적화, 의존성 라이브러리(CUDA, ffmpeg, openCV 등) 충돌 방지 등 복잡한 백엔드 아키텍처 구축이 필요합다.
2. **단편적 인식을 통합하는 프롬프팅 난이도**: 분해된(Deconstructed) 데이터를 LLM이 읽고 '통합된 문맥'으로 해석하도록 이어 붙여줄 고도의 프롬프트 엔지니어링이 필요합니다.

### 💡 결론 (Conclusion)
**우리의 목표는 단순 분석 레포트 제시가 아니라, 그 결과를 바탕으로 한 'FFmpeg 자동 렌더링(컷편집)'**입니다. FFmpeg에 던지는 타임스탬프 배열에 0.1초의 환각(Hallucination) 오차라도 있으면 시스템의 신뢰도가 크게 붕괴되므로, 수리적 정밀도가 생명인 **접근 방식 B (모듈 조합형 Engine 1)** 시스템 구조만이 프로젝트의 완성도를 책임질 수 있습니다.

---

## �📄 2. 핵심 데이터 파이프라인: JSON 통신 스키마

시스템의 성공은 Engine 2에서 Engine 4로 넘어가는 JSON(설계도)이 얼마나 상세하냐에 달려있습니다.

### `Filming_Guide.json` (자동 편집 설계도 겸 유저 설명서)
```json
{
  "project_id": "auto_edit_task_8923",
  "product_context": {
    "name": "프리미엄 무소음 미니 안마기",
    "key_features": ["45dB 저소음", "300g 초경량"]
  },
  "overall_directive": "빠른 템포감(컷당 평균 1.5초) 유지. 시선 집중을 위해 하드 컷 및 줌-인 모션 극대화.",
  
  "actionable_shot_list": [
    {
      "shot_id": "S01",
      "purpose": "Hook (문제 제기)",
      "target_duration_sec": 1.5,
      "filming_guide": {
        "camera_angle": "얼굴 위주의 꽉 찬 클로즈업 샷",
        "action": "피곤하고 지친 표정으로 카메라를 응시",
        "script": "현대인들, 아직도 손으로 뭉친 곳 매일 누르세요?"
      },
      "editing_instruction": {
        "transition_in": "none",
        "audio_speed_multiplier": 1.1,  // 타이트하고 긴장된 전개를 위해 재생 속도 업
        "visual_effect": "none",
        "caption": {
          "text": "아직도 손으로 풀고 계신가요?",
          "style": "bold_white_thick_black_stroke", // 흰 글자 까만 테두리
          "animation": "none",
          "position_percent_y": 80    // 하단 중앙
        },
        "transition_out": "hard_cut"
      }
    },
    {
      "shot_id": "S02",
      "purpose": "Solution (제품 및 장점 소개)",
      "target_duration_sec": 1.2,
      "filming_guide": {
        "camera_angle": "손에 들린 마사지건 위주의 제품 포커스 샷",
        "action": "기기를 작동시키고(떨림) 경량감을 강조하듯 가볍게 쥔 모션",
        "script": "이거 하나면 소음 없이 싹 사라집니다."
      },
      "editing_instruction": {
        "transition_in": "hard_cut",
        "audio_speed_multiplier": 1.0,
        "visual_effect": "digital_zoom_in_115",    // 서서히 다가가는 줌 효과
        "caption": {
          "text": "무소음으로 싹! 끝!",
          "style": "bold_yellow_thick_black_stroke", // 노란 자막 강조
          "animation": "pop_up",
          "position_percent_y": 50    // 중앙
        },
        "transition_out": "hard_cut"
      }
    }
    // ... [다양한 샷 시퀀스(기능시연, 후킹종결 등) 15~20개 배치]
  ]
}
```

---

## 🛠️ 3. 개발 로드맵 가이드라인

### Phase 1: 기반 아키텍처 및 Engine 1 파일럿 구축 (분해기)
- **Goal:** 기존 `bukae-analyzer` 코드를 재편성하여 완벽한 `Benchmark_Skeleton.json` 출력.
- **Tasks:**
  - OpenCV, PySceneDetect 기반 비디오 컷 타임스탬프 슬라이서 모듈화.
  - WhisperX 및 FastWhisper 기반의 발화 싱크 및 화자/오디오 텐션 스코어링 모듈화.
  - OCR 좌표를 기반으로 자막 영역만 크롭한 뒤 VLM(Gemini)에 '팝업 효과가 있는지, 색상/테두리는 뭔지' 프롬프팅 하는 로직 추가.

### Phase 2: Engine 2 (가이드/퓨전 모듈) 구축
- **Goal:** 제품 정보를 입력받아 `Filming_Guide.json`을 뱉는 로직.
- **Tasks:**
  - "이 영상의 호흡과 속도감을 따르되, 제품은 [안마기]로 치환해줘" 라는 Core Prompt 체이닝 구축.
  - pydantic 모델을 적극 도입해 LLM의 응답이 JSON Schema(shot길이, 위치, 효과 등) 무너짐 없이 엄격히 준수하도록 체계화.

### Phase 3: Engine 3 (A컷 추출기) 및 Engine 4 (V-Editor)
- **Goal:** 사용자의 거친 생 영상을 받아 가이드 시간에 맞춰 크롭하고 이어 붙이기.
- **Tasks:**
  - 사용자 영상에 음성 감지(VAD)를 걸어 더듬는 구간, 정적이 흐르는 묵음 구간 필터링.
  - FFmpeg Python Wrapper인 `ffmpeg-python`을 활용해 동적 빌더(Builder) 스크립트 작성. JSON의 `Editing Instruction`을 파싱해서 스트림을 병합.
  - `drawtext` 필터를 활용한 폰트 스트로크 및 디자인 합성 빌더 제작.

---

## 💡 개발 시 고려사항 및 베스트 프랙티스

1. **상태 관리의 격리화:** 모듈들이 병렬로 엄청난 GPU 자원을 먹게 되므로(`extract_features.py` 사례 참고), 각각의 Engine 엔진은 비동기 파이프라인에서 완전히 독립되어 Queue (예: Redis, RabbitMQ 혹은 단순 폴더 Watchdog) 기반으로 동작해야 안정적입니다.
2. **에러 핸들링 (얼라이먼트 어긋남):** Engine 4에서 렌더링 시 "원해야 하는 컷은 1.5초인데, 사용자가 보낸 A컷은 1.0초" 밖에 안될 수 있습니다. 이때 '마지막 프레임을 0.5초 정지(Freeze)시켜 때울 것인지', '재생 속도를 1.5배 느리게 만들 것인지'에 대한 오차 보정 휴리스틱 규칙이 FFmpeg 단에 반드시 들어가야 합니다.
3. **사용자 경험(UI) 분리 연동성:** 시스템 특성 상 Engine 2가 뱉은 `Filming_Guide.json`을 바탕으로 웹 프론트나 앱에서 예쁜 카드형 가이드보드(UI)를 띄워줘야 하므로 API(FastAPI 권장) 설계 시 JSON 포맷을 Strict 화해야 합니다. 
