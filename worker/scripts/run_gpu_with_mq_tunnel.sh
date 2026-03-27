#!/bin/bash

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

if [ -f "$PROJECT_ROOT/.env" ]; then
    set -a
    # shellcheck disable=SC1091
    . "$PROJECT_ROOT/.env"
    set +a
fi

require_env() {
    local name="$1"
    if [ -z "${!name:-}" ]; then
        echo "❌ Error: $name 값이 필요합니다."
        exit 1
    fi
}

require_env "MQ_TUNNEL_SSH_HOST"
require_env "MQ_TUNNEL_REMOTE_HOST"

MQ_TUNNEL_BIND_ADDRESS="${MQ_TUNNEL_BIND_ADDRESS:-127.0.0.1}"
MQ_TUNNEL_LOCAL_PORT="${MQ_TUNNEL_LOCAL_PORT:-5672}"
MQ_TUNNEL_REMOTE_PORT="${MQ_TUNNEL_REMOTE_PORT:-5672}"
MQ_TUNNEL_SSH_PORT="${MQ_TUNNEL_SSH_PORT:-22}"

if [ -n "${AMQP_URL:-}" ]; then
    case "$AMQP_URL" in
        *@127.0.0.1:*|*@localhost:*)
            ;;
        *)
            echo "❌ Error: AMQP_URL 이 localhost 가 아닌 원격 호스트를 가리키고 있습니다."
            echo "   SSH 터널을 사용하려면 AMQP_URL 을 127.0.0.1:${MQ_TUNNEL_LOCAL_PORT} 로 바꾸거나,"
            echo "   AMQP_URL 을 제거하고 RABBITMQ_HOST/RABBITMQ_PORT 방식을 사용하세요."
            exit 1
            ;;
    esac
fi

if [ -z "${AMQP_URL:-}" ]; then
    export RABBITMQ_HOST="${RABBITMQ_HOST:-127.0.0.1}"
    export RABBITMQ_PORT="${RABBITMQ_PORT:-$MQ_TUNNEL_LOCAL_PORT}"
fi

SSH_TARGET="${MQ_TUNNEL_SSH_HOST}"
if [ -n "${MQ_TUNNEL_SSH_USER:-}" ]; then
    SSH_TARGET="${MQ_TUNNEL_SSH_USER}@${MQ_TUNNEL_SSH_HOST}"
fi

SSH_ARGS=(
    -N
    -p "$MQ_TUNNEL_SSH_PORT"
    -o ExitOnForwardFailure=yes
    -o ServerAliveInterval=60
    -o ServerAliveCountMax=3
    -o TCPKeepAlive=yes
    -L "${MQ_TUNNEL_BIND_ADDRESS}:${MQ_TUNNEL_LOCAL_PORT}:${MQ_TUNNEL_REMOTE_HOST}:${MQ_TUNNEL_REMOTE_PORT}"
)

if [ -n "${MQ_TUNNEL_SSH_IDENTITY_FILE:-}" ]; then
    SSH_ARGS+=(-i "$MQ_TUNNEL_SSH_IDENTITY_FILE")
fi

cleanup() {
    if [ -n "${TUNNEL_PID:-}" ] && kill -0 "$TUNNEL_PID" 2>/dev/null; then
        echo "🛑 SSH 터널 종료 중 (PID: $TUNNEL_PID)"
        kill "$TUNNEL_PID" 2>/dev/null || true
        wait "$TUNNEL_PID" 2>/dev/null || true
    fi
}

trap cleanup EXIT INT TERM

if command -v lsof >/dev/null 2>&1 && lsof -nP -iTCP:"$MQ_TUNNEL_LOCAL_PORT" -sTCP:LISTEN >/dev/null 2>&1; then
    echo "❌ Error: 로컬 포트 ${MQ_TUNNEL_LOCAL_PORT} 가 이미 사용 중입니다."
    echo "   기존 프로세스를 정리하거나 MQ_TUNNEL_LOCAL_PORT 를 다른 값으로 바꿔주세요."
    exit 1
fi

echo "=========================================="
echo "🔐 RabbitMQ SSH Tunnel + GPU Worker"
echo "=========================================="
echo "   SSH Target   : $SSH_TARGET:$MQ_TUNNEL_SSH_PORT"
echo "   Remote MQ    : ${MQ_TUNNEL_REMOTE_HOST}:${MQ_TUNNEL_REMOTE_PORT}"
echo "   Local Bind   : ${MQ_TUNNEL_BIND_ADDRESS}:${MQ_TUNNEL_LOCAL_PORT}"

ssh "${SSH_ARGS[@]}" "$SSH_TARGET" &
TUNNEL_PID=$!

sleep 2
if ! kill -0 "$TUNNEL_PID" 2>/dev/null; then
    echo "❌ Error: SSH 터널 프로세스가 바로 종료되었습니다."
    wait "$TUNNEL_PID"
    exit 1
fi

echo "✅ SSH 터널 연결 완료 (PID: $TUNNEL_PID)"
echo "🚀 GPU worker 실행을 시작합니다."

"$SCRIPT_DIR/run_gpu.sh"
