# -------------------------
# Dockerfile (Playwright 1.45.0 + Python)
# -------------------------
    FROM mcr.microsoft.com/playwright/python:v1.45.0-jammy

    # 작업 디렉토리 설정
    WORKDIR /usr/src/app
    
    # root 권한으로 시스템 패키지 설치 (ffmpeg 등)
    USER root
    RUN apt-get update && apt-get install -y --no-install-recommends \
        ffmpeg \
        imagemagick \
        fonts-nanum \
        ca-certificates \
        git \
        build-essential \
        && fc-cache -fv \
        && rm -rf /var/lib/apt/lists/*
    
    # ImageMagick의 보안 정책 파일을 비활성화하여 MoviePy의 TextClip이 동작하도록 함
    # (주의: 보안 영향을 확인하세요)
    RUN if [ -f /etc/ImageMagick-6/policy.xml ]; then mv /etc/ImageMagick-6/policy.xml /etc/ImageMagick-6/policy.xml.off; fi
    
    # Playwright 브라우저 설치 경로 환경변수(캐시 목적)
    ENV PLAYWRIGHT_BROWSERS_PATH=/usr/src/app/ms-playwright
    
    # requirements 먼저 복사하여 레이어 캐시 활용
    COPY requirements.txt ./
    
    # pip로 의존성 설치
    RUN pip install --no-cache-dir -r requirements.txt
    
    # Playwright 브라우저 바이너리/시스템 의존성 설치
    RUN python -m playwright install --with-deps
    
    # 애플리케이션 코드 복사
    COPY . .
    
    # 서비스 계정 키가 빌드 컨텍스트에 있을 경우(개발용)
    # -> 빌드 시점에 파일을 이미지에 포함시키는 방식 (주의: 키가 이미지에 포함되므로 보안상 권장하지 않음)
    # 아래 COPY 라인을 사용하려면 반드시 .gitignore에 firebase-key.json을 추가하세요.
    # COPY firebase-key.json /usr/src/app/firebase-key.json
    
    # 환경변수로 GOOGLE_APPLICATION_CREDENTIALS를 설정하면 앱이 해당 경로를 참조하도록 합니다.
    # (권장: 프로덕션에서는 Docker secret 또는 마운트 방식 사용)
    ENV GOOGLE_APPLICATION_CREDENTIALS=/usr/src/app/firebase-key.json
    ENV FIREBASE_STORAGE_BUCKET=bookae-ca660.appspot.com
    
    # non-root 사용자 생성 및 소유권 변경
    RUN useradd -ms /bin/bash appuser && chown -R appuser:appuser /usr/src/app
    
    # appuser로 전환
    USER appuser
    
    # appuser 권한으로 모델 다운로드 스크립트를 실행 (만약 모델이 크다면 빌드타임에 캐시됨)
    # (주의: 모델 다운로드가 필요 없거나 권한 이슈가 있으면 이 라인을 주석 처리)
    RUN python app/download_model.py
    
    # 기본 커맨드 (docker-compose에서 override 가능)
    CMD ["celery", "-A", "app.celery", "worker", "-l", "info"]
    