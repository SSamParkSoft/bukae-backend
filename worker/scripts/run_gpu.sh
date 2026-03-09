#!/bin/bash

# ==================================================================================
# 🚀 Bukae GPU Worker Manual Runner (Conda Edition) - NVENC 빌드 버전
# ==================================================================================

CONDA_ENV_NAME="bukae-worker"
PROJECT_ROOT="$(cd "$(dirname "$0")/.." && pwd)"

echo "=========================================="
echo "🎬 Bukae GPU Worker Manager (Conda + Custom FFmpeg)"
echo "=========================================="

# Conda 초기화 (사용자 환경에 따라 경로 다를 수 있음)
if [ -f "$HOME/anaconda3/etc/profile.d/conda.sh" ]; then
    . "$HOME/anaconda3/etc/profile.d/conda.sh"
elif [ -f "$HOME/miniconda3/etc/profile.d/conda.sh" ]; then
    . "$HOME/miniconda3/etc/profile.d/conda.sh"
elif [ -f "/opt/conda/etc/profile.d/conda.sh" ]; then
    . "/opt/conda/etc/profile.d/conda.sh"
fi

eval "$(conda shell.bash hook)"

if ! command -v conda &> /dev/null; then
    echo "❌ Error: 'conda'git checkout .명령어를 찾을 수 없습니다."
    exit 1
fi

# 1. 가상환경 확인 및 생성 (ffmpeg는 직접 빌드하므로 설치 안 함)
if conda info --envs | grep -q "$CONDA_ENV_NAME"; then
    echo "✅ 기존 가상환경($CONDA_ENV_NAME)을 감지했습니다."
else
    echo "📦 새 가상환경 생성 ($CONDA_ENV_NAME)..."
    conda create -n $CONDA_ENV_NAME python=3.11 -y
fi

conda activate $CONDA_ENV_NAME

# 직접 빌드 FFmpeg 우선 사용 강제
export PATH="$CONDA_PREFIX/bin:$PATH"

echo "🛠️ FFmpeg 경로: $(which ffmpeg)"
ffmpeg -version | head -n 1

# NVENC 지원 확인 (실패 시 종료)
if ! ffmpeg -encoders | grep -q h264_nvenc; then
    echo "❌ 치명적 오류: h264_nvenc 인코더가 감지되지 않습니다!"
    echo "   직접 빌드한 FFmpeg가 제대로 설치되지 않았습니다."
    exit 1
fi
echo "✅ NVENC (h264_nvenc) 지원 확인 완료!"

# 나머지 설정
export TZ="Asia/Seoul"
export USE_GPU_ACCELERATION="${USE_GPU_ACCELERATION:-true}"

# 공유 GPU 서버 기본값: balanced profile
# - bukae-ai: 0,1,2,3
# - render worker: 4,5,6,7
export GPU_ALLOWED_IDS="${GPU_ALLOWED_IDS:-4,5,6,7}"
export CUDA_VISIBLE_DEVICES="${CUDA_VISIBLE_DEVICES:-$GPU_ALLOWED_IDS}"

IFS=',' read -r -a GPU_ID_ARRAY <<< "$GPU_ALLOWED_IDS"
export GPU_DEVICE_COUNT="${GPU_DEVICE_COUNT:-${#GPU_ID_ARRAY[@]}}"

WORKER_CONCURRENCY="${WORKER_CONCURRENCY:-$GPU_DEVICE_COUNT}"

# .env 체크
if [ ! -f "$PROJECT_ROOT/.env" ]; then
    echo "❌ Error: .env 파일이 없습니다!"
    exit 1
fi
echo "✅ .env 파일 감지됨."

# 작업 디렉토리
mkdir -p temp cache
echo "📂 작업 디렉토리 준비: $(pwd)/temp"

# Celery 워커 실행
echo "🚀 Celery Worker 시작 (GPU Mode)"
echo "   허용 GPU: $GPU_ALLOWED_IDS"
echo "   워커 동시성: $WORKER_CONCURRENCY"
exec celery -A src.celery_app worker \
    --loglevel=info \
    -Q studio.work.queue \
    -c "$WORKER_CONCURRENCY" \
    -n gpu-worker@%h
