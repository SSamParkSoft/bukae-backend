#!/bin/bash

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

cd "$PROJECT_ROOT"

if [ -f "$PROJECT_ROOT/.env" ]; then
    set -a
    # shellcheck disable=SC1091
    source "$PROJECT_ROOT/.env"
    set +a
fi

MQ_TUNNEL_REMOTE_HOST="${MQ_TUNNEL_REMOTE_HOST:-127.0.0.1}"
MQ_TUNNEL_REMOTE_PORT="${MQ_TUNNEL_REMOTE_PORT:-5672}"
MQ_TUNNEL_LOCAL_PORT="${MQ_TUNNEL_LOCAL_PORT:-5672}"
MQ_TUNNEL_BIND_ADDRESS="${MQ_TUNNEL_BIND_ADDRESS:-127.0.0.1}"

pkill -f "ssh .*${MQ_TUNNEL_BIND_ADDRESS}:${MQ_TUNNEL_LOCAL_PORT}:${MQ_TUNNEL_REMOTE_HOST}:${MQ_TUNNEL_REMOTE_PORT}" || true
pkill -f "celery -A src.celery_app worker -Q studio.work.queue" || true
pkill -f "celery -A src.celery_app worker -Q python.internal.status.queue" || true

echo "✅ SSH 터널, heavy worker, light worker 종료 요청 완료"
