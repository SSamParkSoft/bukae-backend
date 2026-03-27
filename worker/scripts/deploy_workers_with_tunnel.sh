#!/bin/bash

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
LOG_DIR="$PROJECT_ROOT/logs"

cd "$PROJECT_ROOT"
mkdir -p "$LOG_DIR"

set -a
# shellcheck disable=SC1091
source "$PROJECT_ROOT/.env"
set +a

require_env() {
    local name="$1"
    if [ -z "${!name:-}" ]; then
        echo "❌ Error: $name 값이 필요합니다."
        exit 1
    fi
}

require_env "AMQP_URL"
require_env "MQ_TUNNEL_SSH_HOST"
require_env "MQ_TUNNEL_SSH_USER"
require_env "MQ_TUNNEL_SSH_IDENTITY_FILE"
require_env "MQ_TUNNEL_REMOTE_HOST"

if [[ "$AMQP_URL" != *"@127.0.0.1:"* ]] && [[ "$AMQP_URL" != *"@localhost:"* ]]; then
    echo "❌ Error: AMQP_URL 은 SSH 터널 로컬 주소(127.0.0.1 또는 localhost)를 가리켜야 합니다."
    exit 1
fi

MQ_TUNNEL_SSH_PORT="${MQ_TUNNEL_SSH_PORT:-22}"
MQ_TUNNEL_REMOTE_PORT="${MQ_TUNNEL_REMOTE_PORT:-5672}"
MQ_TUNNEL_LOCAL_PORT="${MQ_TUNNEL_LOCAL_PORT:-5672}"
MQ_TUNNEL_BIND_ADDRESS="${MQ_TUNNEL_BIND_ADDRESS:-127.0.0.1}"
TZ_VALUE="${TZ:-Asia/Seoul}"
GPU_IDS="${CUDA_VISIBLE_DEVICES:-${GPU_ALLOWED_IDS:-4,5,6,7}}"
HEAVY_CONCURRENCY="${WORKER_CONCURRENCY:-4}"
LIGHT_CONCURRENCY="${LIGHT_WORKER_CONCURRENCY:-10}"
LIGHT_NAME="${LIGHT_WORKER_NAME:-light@%h}"

chmod 400 "$MQ_TUNNEL_SSH_IDENTITY_FILE" || true

echo "[1/6] 기존 프로세스 정리"
pkill -f "ssh .*${MQ_TUNNEL_BIND_ADDRESS}:${MQ_TUNNEL_LOCAL_PORT}:${MQ_TUNNEL_REMOTE_HOST}:${MQ_TUNNEL_REMOTE_PORT}" || true
pkill -f "celery -A src.celery_app worker -Q studio.work.queue" || true
pkill -f "celery -A src.celery_app worker -Q python.internal.status.queue" || true

sleep 2

echo "[2/6] SSH 터널 시작"
nohup ssh \
    -i "$MQ_TUNNEL_SSH_IDENTITY_FILE" \
    -p "$MQ_TUNNEL_SSH_PORT" \
    -o StrictHostKeyChecking=accept-new \
    -o ExitOnForwardFailure=yes \
    -o ServerAliveInterval=60 \
    -o ServerAliveCountMax=3 \
    -o TCPKeepAlive=yes \
    -N \
    -L "${MQ_TUNNEL_BIND_ADDRESS}:${MQ_TUNNEL_LOCAL_PORT}:${MQ_TUNNEL_REMOTE_HOST}:${MQ_TUNNEL_REMOTE_PORT}" \
    "${MQ_TUNNEL_SSH_USER}@${MQ_TUNNEL_SSH_HOST}" \
    > "$LOG_DIR/mq_tunnel.log" 2>&1 &

sleep 3

echo "[3/6] SSH 터널 확인"
if ! ss -ltn | grep -q "${MQ_TUNNEL_BIND_ADDRESS}:${MQ_TUNNEL_LOCAL_PORT}"; then
    echo "❌ Error: SSH 터널이 열리지 않았습니다."
    tail -n 100 "$LOG_DIR/mq_tunnel.log" || true
    exit 1
fi

echo "[4/6] Heavy worker 시작"
nohup env \
    TZ="$TZ_VALUE" \
    CUDA_VISIBLE_DEVICES="$GPU_IDS" \
    GPU_ALLOWED_IDS="$GPU_IDS" \
    WORKER_CONCURRENCY="$HEAVY_CONCURRENCY" \
    bash "$SCRIPT_DIR/run_gpu.sh" \
    > "$LOG_DIR/worker_heavy.log" 2>&1 &

echo "[5/6] Light worker 시작"
nohup env TZ="$TZ_VALUE" conda run --no-capture-output -n bukae-worker \
    celery -A src.celery_app worker \
    -Q python.internal.status.queue \
    -P gevent \
    -c "$LIGHT_CONCURRENCY" \
    -n "$LIGHT_NAME" \
    --loglevel=info \
    > "$LOG_DIR/worker_light.log" 2>&1 &

sleep 5

echo "[6/6] 프로세스 및 포트 확인"
ps -ef | grep "celery -A src.celery_app" | grep -v grep || true
echo
ss -ltnp | grep ":${MQ_TUNNEL_LOCAL_PORT} " || true
echo
echo "✅ 배포 완료"
echo "   터널 로그 : $LOG_DIR/mq_tunnel.log"
echo "   heavy 로그: $LOG_DIR/worker_heavy.log"
echo "   light 로그: $LOG_DIR/worker_light.log"
echo
echo "실시간 로그 확인:"
echo "tail -F -v $LOG_DIR/mq_tunnel.log $LOG_DIR/worker_heavy.log $LOG_DIR/worker_light.log"
