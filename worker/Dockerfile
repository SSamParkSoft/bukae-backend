# 1. Base Image: 빌드 및 실행 안정성이 검증된 Python Slim 버전 사용
FROM python:3.11-slim

# 2. 환경 변수 설정 (런타임 최적화)
ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    LANG=C.UTF-8 \
    LC_ALL=C.UTF-8 \
    TZ=Asia/Seoul

# 3. 필수 시스템 패키지 설치 및 최적화
# - 한 번의 RUN 명령으로 레이어를 최소화하고 캐시 삭제로 용량 최적화
RUN apt-get update && apt-get install -y --no-install-recommends \
    ffmpeg \
    fonts-nanum \
    fontconfig \
    curl \
    tini \
    && fc-cache -fv \
    && apt-get clean \
    && rm -rf /var/lib/apt/lists/*

# 모든 .ttf 또는 .otf 파일을 시스템 전역 폰트 경로로 복사합니다.
COPY assets/fonts/ /usr/share/fonts/truetype/custom/
RUN fc-cache -fv
# 4. 작업 및 임시 공간 설정
WORKDIR /usr/src/app

# - 보안을 위해 root 대신 celery 유저 사용
# - FFmpeg 작업에 필요한 /workspace 폴더 소유권 선점
RUN useradd -m -s /bin/bash celery && \
    mkdir -p /workspace/temp && \
    chown -R celery:celery /workspace /usr/src/app

# 5. 의존성 설치 (Layer Cache 최적화)
# - 소스 코드보다 requirements를 먼저 복사하여 패키지 빌드 시간을 단축
COPY --chown=celery:celery requirements.txt .
RUN pip install --no-cache-dir --upgrade pip && \
    pip install --no-cache-dir -r requirements.txt

# 6. 소스 코드 복사 및 실행 환경 준비
COPY --chown=celery:celery . .

# 윈도우/리눅스 개행 문자 호환성 및 실행 권한 해결
RUN sed -i 's/\r$//' start.sh && \
    chmod +x start.sh

# 7. 유저 전환 (보안 강화)
USER celery

# 8. 컨테이너 헬스체크 (시스템 모니터링 연동용)
# - Celery 워커의 연결 상태를 주기적으로 확인
HEALTHCHECK --interval=30s --timeout=10s --start-period=5s --retries=3 \
    CMD celery -A src.celery_app status || exit 1

# 9. 최종 실행 명령 (Zombie Process 방지)
# - Tini를 PID 1로 설정하여 좀비 프로세스(defunct)를 자동으로 수거합니다.
# - FFmpeg 등 자식 프로세스를 많이 생성하는 워커 환경에서 필수적입니다.
ENTRYPOINT ["/usr/bin/tini", "--", "./start.sh"]
CMD ["celery", "-A", "src.celery_app", "worker", "--loglevel=info"]

#test