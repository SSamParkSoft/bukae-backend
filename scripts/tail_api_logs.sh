#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
API_SERVER_DIR="${API_SERVER_DIR:-$ROOT_DIR/api-server}"
LOG_DIR="${SPRING_LOG_DIR:-$API_SERVER_DIR/logs}"
APP_LOG_FILE="${SPRING_APP_LOG_FILE:-$LOG_DIR/application.log}"
ERROR_LOG_FILE="${SPRING_ERROR_LOG_FILE:-$LOG_DIR/error.log}"
COLORIZER="$ROOT_DIR/scripts/colorize_spring_log_stream.awk"

timestamp() {
  date '+%Y-%m-%d %H:%M:%S %Z'
}

log_info() {
  echo "[$(timestamp)] [api-tail] $*"
}

should_colorize() {
  [[ "${BUKAE_LOG_COLOR:-auto}" == "always" ]] && return 0
  [[ "${BUKAE_LOG_COLOR:-auto}" == "never" ]] && return 1
  [[ -n "${NO_COLOR:-}" ]] && return 1
  [[ -t 1 ]] && [[ -f "$COLORIZER" ]]
}

tail_logs() {
  if should_colorize; then
    tail "$@" -F "$APP_LOG_FILE" "$ERROR_LOG_FILE" | awk -f "$COLORIZER"
  else
    tail "$@" -F "$APP_LOG_FILE" "$ERROR_LOG_FILE"
  fi
}

mkdir -p "$LOG_DIR"
touch "$APP_LOG_FILE" "$ERROR_LOG_FILE"

if [[ $# -eq 0 ]]; then
  log_info "tailing Spring API logs"
  log_info "application_log=$APP_LOG_FILE"
  log_info "error_log=$ERROR_LOG_FILE"
  tail_logs -n 100
else
  log_info "tailing Spring API logs with custom args: $*"
  log_info "application_log=$APP_LOG_FILE"
  log_info "error_log=$ERROR_LOG_FILE"
  tail_logs "$@"
fi
