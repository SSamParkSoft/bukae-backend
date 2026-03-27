#!/bin/bash

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
LOG_DIR="$PROJECT_ROOT/logs"

mkdir -p "$LOG_DIR"

tail -F -v \
    "$LOG_DIR/mq_tunnel.log" \
    "$LOG_DIR/worker_heavy.log" \
    "$LOG_DIR/worker_light.log"
