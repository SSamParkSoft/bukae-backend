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

MQ_TUNNEL_LOCAL_PORT="${MQ_TUNNEL_LOCAL_PORT:-5672}"

echo "[celery processes]"
ps -ef | grep "celery -A src.celery_app" | grep -v grep || true
echo
echo "[tunnel port]"
ss -ltnp | grep ":${MQ_TUNNEL_LOCAL_PORT} " || true
