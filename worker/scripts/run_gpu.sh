#!/bin/bash

# ==================================================================================
# 🚀 Bukae GPU Worker Manual Runner (Conda Edition)
# Sudo 권한이 없는 환경에서 Conda를 이용해 Python 3.11과 FFmpeg를 설치하고 실행합니다.
# ==================================================================================

CONDA_ENV_NAME="bukae-worker"
PROJECT_ROOT="$(cd "$(dirname "$0")/.." && pwd)" # worker 디렉토리

echo "=========================================="
echo "🎬 Bukae GPU Worker Manager (Conda)"
echo "=========================================="

# 0. Conda 초기화 확인
# 스크립트 내에서 conda 명령어를 쓰기 위한 hook 실행
eval "$(conda shell.bash hook)"

if ! command -v conda &> /dev/null; then
    echo "❌ Error: 'conda' 명령어를 찾을 수 없습니다. Anaconda/Miniconda 활성화 후 다시 실행해주세요."
    exit 1
fi

# 1. Conda 가상환경 존재 여부 확인 및 생성
if conda info --envs | grep -q "$CONDA_ENV_NAME"; then
    echo "✅ 기존 가상환경($CONDA_ENV_NAME)을 감지했습니다."
else
    echo "📦 새 가상환경($CONDA_ENV_NAME)을 생성합니다... (Python 3.11 & FFmpeg 6.1)"
    # [Fix] 최신 FFmpeg(7.x)는 최신 드라이버(570+)를 요구하므로, 
    #       현재 서버 드라이버(12.2/535+)와 호환되는 6.1 버전을 고정 설치합니다.
    conda create -n $CONDA_ENV_NAME python=3.11 "ffmpeg=6.1.1" -c conda-forge -y
fi

# 2. 가상환경 활성화
echo "🔌 가상환경($CONDA_ENV_NAME) 활성화 중..."
conda activate $CONDA_ENV_NAME

# 3. Python 패키지 설치
echo "📥 의존성 패키지 확인 및 설치..."
cd "$PROJECT_ROOT"
pip install --upgrade pip
pip install -r requirements.txt

# 3.1 .env 파일 존재 확인 (필수)
if [ ! -f ".env" ]; then
    echo "❌ Error: .env 파일이 없습니다!"
    echo "   .env.example 파일을 복사하여 .env를 만들고 설정을 채워주세요."
    exit 1
fi
echo "✅ .env 파일 감지됨."

# 4. 환경 변수 및 실행 설정
export TZ="Asia/Seoul"
export USE_GPU_ACCELERATION="true" 
# [중요] Conda로 설치한 FFmpeg가 우선 순위를 갖도록 확인
echo "🛠️ FFmpeg 경로 확인: $(which ffmpeg)"

# 5. 실행
echo "🚀 Celery Worker 시작 (GPU Mode - 8x Multi-Process)..."

# [Safe Path] 임시 디렉토리 생성 (Non-Sudo 대응)
mkdir -p temp
mkdir -p cache
echo "📂 작업 디렉토리 준비: $(pwd)/temp"

# [Concurrency Strategy]
# -c 8: 워커 프로세스 8개 생성 (GPU 0~7 대응)
# -P gevent: I/O 바운드 작업(상태 업데이트)이 섞여있어도 효율적이나, 
#            여기서는 CPU/GPU 연산이 주가 되므로 기본 'prefork' 방식이 안정적임 (기본값)
#            단, 메모리 사용량 주의 필요.
exec celery -A src.celery_app worker \
    --loglevel=info \
    -Q studio.work.queue \
    -c 8 \
    -n gpu-worker@%h
