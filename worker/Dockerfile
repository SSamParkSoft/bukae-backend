# 1. 베이스 이미지: 가볍고 안정적인 Python 3.11 Slim (Debian Bookworm 기반)
# Alpine 리눅스는 musl libc를 사용하여 FFmpeg/NumPy 등과 호환성 문제가 잦으므로 Slim 추천
FROM python:3.11-slim

# 2. 환경 변수 설정
# - PYTHONUNBUFFERED=1: 로그가 버퍼링 없이 즉시 출력되도록 설정 (실시간 로그 확인용)
# - PYTHONDONTWRITEBYTECODE=1: .pyc 컴파일 파일 생성 방지 (이미지 크기 절약)
# - LANG/LC_ALL: 컨테이너 내부 인코딩을 UTF-8로 강제 (한글 깨짐 방지 핵심)
ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    LANG=C.UTF-8 \
    LC_ALL=C.UTF-8 \
    PYTHONIOENCODING=utf-8 \
    TZ=Asia/Seoul

# 3. 작업 디렉토리 설정
WORKDIR /usr/src/app



# 4. 필수 시스템 패키지 설치
# - ffmpeg: 영상 처리 핵심 엔진
# - fonts-nanum: 한글 자막 렌더링을 위한 나눔고딕 폰트
# - curl: 헬스체크 및 네트워크 디버깅용
# - fontconfig: 폰트 캐시 갱신 유틸리티 (fc-cache)
RUN apt-get update && apt-get install -y --no-install-recommends \
    ffmpeg \
    fonts-nanum \
    fontconfig \
    curl \
    && rm -rf /var/lib/apt/lists/* \
    # [추가] 폰트 캐시를 강제로 갱신하여 FFmpeg가 폰트를 확실히 인식하게 함
    && fc-cache -fv

# 5. 의존성 파일 복사 및 설치
# 소스 코드보다 requirements.txt를 먼저 복사해야 도커 레이어 캐시를 활용하여 빌드 속도가 빨라짐
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

# 6. 소스 코드 및 실행 스크립트 복사
COPY . .

# 7. 실행 스크립트 권한 부여 및 줄바꿈 문자 수정
RUN sed -i 's/\r$//' start.sh && \
    chmod +x start.sh

# ==============================================================================
# [수정 사항] 권한 설정 부분
# ==============================================================================
# 1. celery 유저 생성
RUN useradd -m celery

# 2. 파이썬 코드에서 사용하려는 /workspace 폴더를 미리 만들고 소유권 변경
# - /workspace/temp 등 하위 폴더 생성 권한을 주기 위해 소유자를 celery로 지정
RUN mkdir -p /workspace && chown -R celery:celery /workspace

# 3. 작업 디렉토리(/usr/src/app)에 대해서도 소유권 부여 (로그나 임시파일 생성 대비)
RUN chown -R celery:celery /usr/src/app

# 이제부터 모든 명령은 celery 유저로 실행됨
USER celery

# 8. 컨테이너 실행 명령
CMD ["./start.sh"]

#test
HEALTHCHECK --interval=30s --timeout=5s \
  CMD celery -A src.celery_app status || exit 1
