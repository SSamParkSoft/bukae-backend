# BUKAE Backend

BUKAE Backend는 AI 기반 숏폼 제작 서비스의 서버 애플리케이션입니다.  
사용자의 영상 제작 요청을 받아 작업을 생성하고, 비동기 렌더링 워커와 연동해 최종 결과물을 사용자 자산으로 관리합니다.

## What It Does

- 영상 제작 Job 생성 및 상태 관리
- RabbitMQ 기반 비동기 렌더링 파이프라인 오케스트레이션
- 완성된 영상 결과물 저장 및 조회
- AI 기반 대본, 촬영 가이드, 메타데이터 생성 지원
- 상품 검색, 제휴 링크, 사용자 인증 및 설정 관리
- 외부 GPU 서버에서 동작하는 agent 파이프라인과 연동

## Architecture

이 저장소는 두 개의 주요 구성요소로 이루어져 있습니다.

- `api-server`: Spring Boot 기반 API 서버
- `worker`: Python Celery 기반 영상 렌더링 워커

`agent` 분석 워커는 별도 GPU 서버에서 운영되며, 이 저장소의 `docker-compose.yml`에는 포함되지 않습니다.

## Tech Stack

### Backend

- Java 21
- Spring Boot 3.5
- Spring MVC
- Spring Security
- Spring Data JPA
- Spring AMQP
- OAuth2 / JWT

### Worker

- Python
- Celery
- ffmpeg-python
- Pillow

### Infrastructure

- PostgreSQL
- RabbitMQ
- Supabase Storage
- Docker Compose

## Purpose

BUKAE Backend는 무거운 미디어 처리 작업과 비즈니스 트랜잭션을 분리해,  
안정적으로 AI 영상 제작 요청을 처리하기 위한 백엔드입니다.
