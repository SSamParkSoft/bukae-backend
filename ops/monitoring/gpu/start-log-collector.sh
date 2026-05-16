#!/usr/bin/env bash
set -euo pipefail

MONITORING_HOME="${MONITORING_HOME:-/home/bukae/monitoring}"
ALLOY_BIN="${ALLOY_BIN:-$MONITORING_HOME/bin/alloy}"
ALLOY_CONFIG="${ALLOY_CONFIG:-$MONITORING_HOME/alloy/config.alloy}"
ALLOY_STORAGE="${ALLOY_STORAGE:-$MONITORING_HOME/alloy/data}"
ALLOY_LOG_DIR="${ALLOY_LOG_DIR:-$MONITORING_HOME/logs}"
ALLOY_LOG_FILE="${ALLOY_LOG_FILE:-$ALLOY_LOG_DIR/alloy.log}"
ALLOY_PID_FILE="${ALLOY_PID_FILE:-$MONITORING_HOME/run/alloy.pid}"
ALLOY_LISTEN_ADDR="${ALLOY_LISTEN_ADDR:-127.0.0.1:12345}"
ROTATE_LOGS_SCRIPT="${ROTATE_LOGS_SCRIPT:-$MONITORING_HOME/rotate-logs.sh}"

mkdir -p "$ALLOY_STORAGE" "$ALLOY_LOG_DIR" "$(dirname "$ALLOY_PID_FILE")"

if [[ ! -x "$ALLOY_BIN" ]]; then
  echo "alloy binary is not executable: $ALLOY_BIN" >&2
  exit 1
fi

if [[ ! -f "$ALLOY_CONFIG" ]]; then
  echo "alloy config does not exist: $ALLOY_CONFIG" >&2
  exit 1
fi

if [[ -x "$ROTATE_LOGS_SCRIPT" ]]; then
  "$ROTATE_LOGS_SCRIPT" "$ALLOY_LOG_FILE"
fi

if [[ -f "$ALLOY_PID_FILE" ]]; then
  existing_pid="$(cat "$ALLOY_PID_FILE" || true)"
  if [[ -n "${existing_pid:-}" ]] && kill -0 "$existing_pid" 2>/dev/null; then
    echo "alloy log collector already running: pid=$existing_pid"
    exit 0
  fi
fi

nohup "$ALLOY_BIN" run \
  --server.http.listen-addr="$ALLOY_LISTEN_ADDR" \
  --storage.path="$ALLOY_STORAGE" \
  "$ALLOY_CONFIG" \
  >>"$ALLOY_LOG_FILE" 2>&1 &

echo "$!" > "$ALLOY_PID_FILE"
echo "alloy log collector started: pid=$(cat "$ALLOY_PID_FILE") log=$ALLOY_LOG_FILE"
