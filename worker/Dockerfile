# -------------------------
# Dockerfile (Python)
# -------------------------
    FROM python:3.11-slim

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
    
    # ImageMagick의 보안 정책을 수정하여 MoviePy TextClip이 임시 파일을 사용하도록 허용합니다.
    # 모든 policy.xml 파일을 찾아 path 관련 권한을 조정합니다.
    RUN find / -name "policy.xml" -exec sed -i 's/<policy domain="path" rights="none" pattern="@\*"/<policy domain="path" rights="read|write" pattern="@\*"/g' {} +
    
    # requirements 먼저 복사하여 레이어 캐시 활용
    COPY requirements.txt ./
    
    # pip로 의존성 설치
    RUN pip install --no-cache-dir -r requirements.txt
    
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
    
    # 기본 커맨드 (docker-compose에서 override 가능)
    CMD ["celery", "-A", "app.celery", "worker", "-l", "info"]

    