# 🚀 BUKAE (부캐) – Backend

<p align="center">
  <img src="docs/logo.png" alt="BUKAE Logo" width="180" />
</p>

<p align="center">
  <strong>AI 기반 자동 영상 생성 파이프라인</strong><br/>
  Spring Boot × Python Celery × RabbitMQ로 구성된 분산 비동기 백엔드
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Java-17-blue" />
  <img src="https://img.shields.io/badge/Spring%20Boot-3.x-brightgreen" />
  <img src="https://img.shields.io/badge/Python-Celery-yellow" />
  <img src="https://img.shields.io/badge/RabbitMQ-Message%20Broker-orange" />
  <img src="https://img.shields.io/badge/Docker-Ready-blue" />
</p>

---

## 📌 Overview

**BUKAE(부캐)**는 사용자가 업로드한 이미지와 상품 설명을 기반으로,  
AI가 자동으로 대본을 생성하고 최종 영상을 렌더링하는  
**지능형 영상 제작 플랫폼**입니다.

본 프로젝트는 **쌈박한 소프트팀**에서 진행한 백엔드 중심 프로젝트로,  
대규모 연산이 필요한 **영상 인코딩 작업**과  
비즈니스 로직의 **트랜잭션 정합성**을 동시에 만족시키기 위해  
Java(Spring Boot)와 Python(Celery)을 결합한  
**분산 비동기 아키텍처**를 채택했습니다.

> 🎯 설계 목표: **확장성 · 안정성 · 트랜잭션 정합성 · 실무 친화성**

---

## 🧠 System Architecture

본 시스템은 **역할 분리와 확장성**을 핵심 설계 원칙으로 합니다.

### Architecture Overview (Text Description)

- **API Server (Spring Boot)**  
  사용자 인증, 도메인 모델 관리, 트랜잭션 제어를 담당하며  
  모든 비즈니스 흐름의 진입점 역할을 수행합니다.

- **Message Broker (RabbitMQ)**  
  API 서버와 작업 워커 간의 언어 중립적 비동기 통신 채널로,  
  작업 부하를 안정적으로 큐잉하고 분산 처리합니다.

- **Task Worker (Python Celery)**  
  CPU 집약적인 영상 렌더링 및 인코딩 작업을 담당하며,  
  FFmpeg와 MoviePy를 활용해 실제 영상 파일을 생성합니다.

- **AI Engine (Gemini)**  
  이미지 분석과 텍스트 생성을 담당하는 멀티모달 AI 엔진으로,  
  씬 단위 대본(JSON)을 자동 생성합니다.

- **Storage (S3 / CDN)**  
  완성된 영상 파일을 저장하고 외부 접근 가능한 URL을 제공합니다.

---

## 🔄 Video Generation Workflow

사용자가 영상 제작을 요청한 순간부터  
최종 영상이 사용자 자산으로 확정되기까지의 전체 흐름은 다음과 같습니다.

### 1️⃣ Job 생성 & 시퀀스 예약

- `POST /api/v1/videos/sequence`
- 사용자별 영상 번호 중복을 방지하기 위해  
  DB **Pessimistic Write Lock** 기반 시퀀스 채번
- `StudioJob` 엔티티를 생성하고 상태를 `READY`로 저장

---

### 2️⃣ AI 기반 데이터 분석

- Gemini API 연동을 통한 이미지 및 상품 정보 분석
- **Scatter-Gather 패턴**을 적용하여 이미지 병렬 처리
- 전용 ThreadPool(`apiExecutor`) 사용으로  
  메인 비즈니스 스레드와 AI 처리 로직 분리

---

### 3️⃣ 비동기 Task 발행

- Spring **Transactional Event Listener** 활용
- DB 트랜잭션 Commit 완료 이후에만  
  RabbitMQ로 인코딩 Task 메시지 발행
- 메시지-DB 상태 불일치 가능성 최소화

---

### 4️⃣ 분산 영상 렌더링

- Celery Worker가 RabbitMQ로부터 Task 수신
- 이미지, 대본, 음성(TTS), BGM을 합성하여 영상 생성
- 완성된 영상 파일을 스토리지에 업로드

---

### 5️⃣ 결과 확정 및 자산화

- 워커 결과(Success / Fail) 수신
- `StudioJob` 상태를 `COMPLETED`로 변경
- `Video` 엔티티를 생성하여 사용자 자산으로 확정

---

## ✨ Technical Highlights

| Category | Solution            | Benefit                          |
|--------|---------------------|----------------------------------|
| 동시성 제어 | Pessimistic Lock    | 영상 시퀀스 중복 원천 차단        |
| 안정성 | MDC + TraceId       | 분산 환경 요청 흐름 추적         |
| 성능 | CompletableFuture   | 외부 AI API 지연 격리             |
| 정합성 | Transactional Event | 메시지-DB 불일치 방지             |
| 보안 | JWT Stateless Auth  | 확장성과 보안성 동시 확보         |

---

## 🧩 API Design

```text
/api/v1/studio/**   → 영상 제작 파이프라인
/api/v1/videos/**   → 결과 영상 관리
````

* 모든 작업은 `jobId (UUID)` 기준으로 상태 추적
* Swagger 기반 API 문서 자동화
* Docs Interface 분리로 Controller 코드 오염 최소화

---

## 🛠 Tech Stack

* **Backend**: Java 17, Spring Boot 3.x
* **Async / Queue**: RabbitMQ, Spring AMQP
* **Worker**: Python, Celery
* **AI**: Gemini API
* **Media**: FFmpeg, MoviePy
* **DB**: MySQL
* **Infra**: Docker, Supabase

---

## ▶️ Getting Started

```bash
# 환경 변수 설정
cp .env.example .env

# 인프라 실행
docker-compose up -d

# 애플리케이션 실행
./gradlew bootRun
```

* Swagger UI: `/swagger-ui.html`

---

## 📈 Why This Project Matters

> **"Spring Boot의 견고한 비즈니스 트랜잭션 관리와
> Python의 강력한 멀티미디어 처리 능력을
> RabbitMQ로 연결한 고가용성 영상 생성 파이프라인"**

BUKAE는 단순 기능 구현을 넘어,
**실제 서비스 환경에서 발생하는 동시성 · 성능 · 안정성 문제를
구조적으로 해결하는 데 초점을 둔 백엔드 프로젝트**입니다.

---

## 👥 Team

* **쌈박한 소프트**

  * Backend Architecture & API Design
  * Distributed Video Processing Pipeline

---

## 📎 References

* API Docs: Swagger UI
* Architecture Description: 본 README 참조

---

<p align="center">
  🔥 <strong>BUKAE – Make Your Second Persona Move</strong> 🔥
</p>

