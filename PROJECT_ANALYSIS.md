# Bookae Studio 프로젝트 분석

이 문서는 Bookae Studio 프로젝트의 전체 구조와 영상 생성 프로세스 로직을 상세하게 분석한 내용입니다.

---

## 1. 프로젝트 개요

Bookae Studio 프로젝트의 핵심 목표는 **상품 정보(이미지, 스크립트)를 바탕으로 짧은 형식의 홍보 영상을 자동으로 생성**하는 것입니다. 이를 위해 다음과 같은 주요 구성 요소들이 유기적으로 연동됩니다.

-   **`api-server`**: 사용자의 요청을 받고, 데이터를 관리하며, 영상 제작 작업을 지시하는 **지휘관** 역할의 Spring Boot 애플리케이션입니다.
-   **`worker`**: `api-server`로부터 작업 지시를 받아, 무거운 영상 편집 및 렌더링을 실제로 수행하는 **실무자** 역할의 Python/Celery 애플리케이션입니다.
-   **`RabbitMQ`**: 두 서비스 간의 작업 지시 및 상태 보고를 비동기적으로 전달하는 **메신저** 역할을 합니다.

---

## 2. 프로젝트 구조 상세 분석

### 2.1. `api-server` (Java / Spring Boot)

-   **역할**: 외부와의 통신(API), 데이터베이스 관리, 작업 생성 및 `worker`에게 작업 전달을 담당합니다.
-   **주요 디렉토리 (`src/main/java/com/java/bookae`)**:
    -   **`product`**:
        -   `Product` (Entity): 상품의 이름, 설명 등 기본 정보를 저장합니다.
        -   `ProductRepository`: `Product` 데이터를 DB에서 조회/저장합니다.
    -   **`studio` (핵심 로직)**:
        -   `StudioJob` (Entity): 영상 제작 작업의 상태(`PENDING`, `PROCESSING`, `COMPLETED` 등), 작업 대상 `productId`, 최종 결과물 등 작업의 모든 과정을 기록하는 핵심 데이터입니다.
        -   `StudioController`: `POST /api/v1/studio/jobs`와 같은 API 엔드포인트를 제공하여 외부로부터 영상 제작 요청을 받습니다.
        -   `StudioService`: 컨트롤러로부터 요청을 받아 `StudioJob`을 생성하고, `RabbitMQ`를 통해 `worker`에게 작업을 전달하는 비즈니스 로직을 수행합니다.
    -   **`video`**:
        -   `Video` (Entity): 최종적으로 완성된 영상의 제목, URL 등의 결과물 정보를 저장하며, 어떤 `StudioJob`에 의해 만들어졌는지 관계를 가집니다.
    -   **`config`**:
        -   `RabbitMQConfig`: `worker`에게 메시지를 보낼 때 필요한 설정(exchange, routing key 등)을 정의합니다.
        -   `DataInitializer`: 애플리케이션 시작 시 테스트용 `Product` 데이터가 없으면 자동으로 생성하여 테스트를 용이하게 합니다.
        -   `application.properties`: `spring.jpa.hibernate.ddl-auto=update` 설정을 통해 애플리케이션 시작 시 JPA 엔티티를 기반으로 DB 스키마를 자동으로 업데이트합니다.

### 2.2. `worker` (Python / Celery)

-   **역할**: `RabbitMQ`를 통해 작업을 수신하고, CPU를 많이 사용하는 실제 영상 렌더링 작업을 비동기적으로 처리합니다.
-   **주요 파일 (`app/`)**:
    -   **`celery.py`**: Celery 워커의 설정 및 진입점입니다.
    -   **`tasks/pipeline_task.py`**: `RabbitMQ`로부터 온 작업 메시지를 가장 먼저 수신하는 태스크입니다. TTS 생성, 비디오 렌더링, 업로드 등 전체 파이프라인을 조율합니다.
    -   **`tasks/ai_tasks.py`**: `run_tts_for_all_scripts` 태스크가 정의되어 있으며, 스크립트 목록을 받아 여러 개의 음성 파일을 생성합니다.
    -   **`tasks/media_tasks.py`**: `render_video_from_pairs` 태스크가 있으며, `auto_create_renderer.py`의 핵심 함수를 호출하여 실제 영상 편집을 수행합니다.
    -   **`core/rendering/auto_create_renderer.py` (실제 편집 로직)**:
        -   `create_video_from_image_audio_pairs` 함수 내에 모든 영상 편집 기능이 구현되어 있습니다.
        -   **MoviePy** 라이브러리를 활용하여 이미지 다운로드, 비율 유지 리사이징, 줌인 효과 적용, 자막(`TextClip`) 생성 및 스타일링, 워터마크 추가, 최종 영상 합성 등 모든 시각적 처리가 여기서 이루어집니다.
    -   **`clients`**:
        -   `tts_client.py`: 텍스트를 음성으로 변환하는 외부 TTS 서비스를 호출합니다.
        -   `storage_client.py`: 완성된 영상을 Firebase Storage와 같은 외부 스토리지에 업로드합니다.

### 2.3. `docker-compose.yml`

-   프로젝트의 모든 서비스(`api-server`, `worker`, `rabbit-consumer`, `rabbitmq`)를 정의하고 연결하여 개발 및 배포 환경을 쉽게 구축할 수 있도록 합니다.

---

## 3. End-to-End 전체 프로세스 로직 (Happy Path)

Bookae Studio에서 영상이 생성되는 일반적인 흐름은 다음과 같습니다.

1.  **[요청] Client → `api-server`**
    -   사용자(예: `test.html` 페이지)는 `productId`와 여러 개의 `imageScriptPairs` (각각 `imageUrl`과 `script` 포함) 데이터를 담아 `POST /api/v1/studio/jobs` API를 호출합니다.

2.  **[작업 생성] `api-server`**
    -   `StudioController`가 요청을 받아 `StudioService`에 전달합니다.
    -   `StudioService`는 `PENDING` 상태의 새로운 `StudioJob` 엔티티를 생성하고 DB에 저장합니다. 이때 고유한 `jobId`가 생성됩니다.
    -   `api-server`는 생성된 `jobId`를 즉시 Client에게 응답으로 돌려주어 작업 추적을 가능하게 합니다.

3.  **[작업 전달] `api-server` → `RabbitMQ`**
    -   `StudioService`는 생성된 `jobId`와 영상 제작에 필요한 모든 데이터(`imageScriptPairs` 등)를 메시지로 만들어 `RabbitMQ`의 특정 큐에 전송합니다.

4.  **[작업 수신] `RabbitMQ` → `worker`**
    -   `worker`의 Celery 태스크 중 `pipeline_task`가 `RabbitMQ` 큐를 구독하고 있다가 메시지를 수신하여 영상 제작 파이프라인을 시작합니다.

5.  **[영상 처리] `worker` (MoviePy 활용)**
    -   `pipeline_task`는 여러 서브 태스크를 조율합니다.
    -   **TTS 생성**: `ai_tasks.run_tts_for_all_scripts`를 호출하여 각 스크립트에 대한 음성 파일(TTS)을 생성합니다.
    -   **영상 렌더링**: `media_tasks.render_video_from_pairs`를 호출하고, 이 태스크는 `auto_create_renderer.py`의 `create_video_from_image_audio_pairs` 함수를 실행합니다.
        -   **이미지 처리**:
            -   제공된 `imageUrl`에서 이미지를 다운로드합니다.
            -   이미지의 **가로/세로 비율을 유지**하면서 영상의 콘텐츠 영역(1080x1570)을 꽉 채우도록 리사이즈하고, 넘치는 부분은 중앙을 기준으로 잘라냅니다.
            -   각 이미지는 해당 장면이 재생되는 동안 **10% 줌인(Ken Burns) 효과**가 적용됩니다.
        -   **자막 처리**:
            -   각 스크립트 텍스트를 `MoviePy`의 `TextClip`으로 변환하여 자막을 생성합니다.
            -   **스타일**: `나눔고딕 볼드` 폰트, 60px 크기, 흰색 글씨에 **3px 두께의 검은색 테두리**를 적용하여 높은 가독성을 확보합니다.
            -   **레이아웃**: 지정된 폭(`SHORTS_W - 120`)에 맞춰 자동으로 줄바꿈되며 중앙 정렬됩니다.
            -   **위치**: 화면 하단의 검은색 바 영역 내에서 콘텐츠 영역에 가깝게 위쪽에 배치됩니다.
        -   **장면 합성**: 검은색 배경 위에 이미지(줌인 효과 적용), 자막을 겹쳐 합성하고, 해당 음성 파일을 입혀 하나의 '장면 클립'을 완성합니다. 각 장면의 길이는 음성 길이에 맞춰집니다.
        -   **최종 조립**: 모든 '장면 클립'들을 `concatenate_videoclips`로 이어 붙여 하나의 긴 비디오를 만듭니다.
        -   **워터마크 추가**: "Bookae" 워터마크를 최종 비디오 위에 합성합니다. 워터마크는 반투명하며, 하단 검은색 바의 **세로 중앙, 오른쪽**에 위치합니다.
        -   **파일 렌더링**: 최종 비디오를 24 FPS, 1080x1920 (세로형) MP4 파일로 렌더링하여 임시 경로에 저장합니다.

6.  **[업로드 및 보고] `worker` → Storage → `api-server`**
    -   `pipeline_task`는 렌더링된 영상 파일을 `storage_client`를 통해 외부 스토리지(예: Firebase Storage)에 업로드하고, 공개 URL을 받습니다.
    -   최종 영상 URL을 포함하여, 작업 완료(`COMPLETED`) 상태를 `RabbitMQ`를 통해 다시 `api-server`에 보고합니다.

7.  **[최종 업데이트] `api-server`**
    -   `api-server`는 `RabbitMQ`로부터 작업 완료 메시지를 수신합니다.
    -   해당 `StudioJob`의 상태를 `COMPLETED`로 업데이트합니다.
    -   최종 영상 URL 등의 정보를 담은 `Video` 엔티티를 생성하고 DB에 저장하며, `StudioJob`과 연결합니다.
    -   WebSocket을 통해 Client에게 해당 `jobId`의 작업이 최종 완료되었음을 실시간으로 알립니다.

---

이러한 과정을 통해 Bookae Studio는 상품 정보로부터 자동으로 고품질의 숏폼 영상을 생성하고 관리합니다.
