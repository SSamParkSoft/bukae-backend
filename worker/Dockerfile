# 1. 베이스 이미지: 가볍고 안정적인 Python 3.11 Slim 버전 (Debian 기반)
# Alpine 리눅스는 FFmpeg 및 Python 라이브러리 호환성 문제가 잦아 Slim 추천
FROM python:3.11-slim

# 2. 환경 변수 설정
# - 파이썬 버퍼링 제거 (로그가 즉시 출력되도록)
# - .pyc 파일 생성 방지
ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1

# 3. 작업 디렉토리 설정
WORKDIR /usr/src/app

# 4. 필수 시스템 패키지 설치
# - ffmpeg: 영상 처리 핵심 엔진
# - fonts-nanum: 한글 자막 렌더링을 위한 폰트 (설치 위치: /usr/share/fonts/truetype/nanum/)
# - curl: 헬스체크 및 디버깅용
RUN apt-get update && apt-get install -y --no-install-recommends \
    ffmpeg \
    fonts-nanum \
    curl \
    && rm -rf /var/lib/apt/lists/*

# 5. 의존성 파일 복사 및 설치
# (캐시 효율성을 위해 requirements.txt만 먼저 복사)
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

# 6. 소스 코드 및 실행 스크립트 복사
COPY . .

# 7. 실행 스크립트 권한 부여
RUN chmod +x start.sh

# 8. 컨테이너 실행 명령 (docker-compose에서 command로 덮어쓰지만 기본값 설정)
CMD ["./start.sh"]