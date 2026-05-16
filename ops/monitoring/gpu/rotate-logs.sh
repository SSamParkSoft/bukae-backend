#!/usr/bin/env bash
set -euo pipefail

MONITORING_HOME="${MONITORING_HOME:-/home/bukae/monitoring}"
MAX_BYTES="${GPU_MONITORING_LOG_MAX_BYTES:-52428800}"
MAX_FILES="${GPU_MONITORING_LOG_MAX_FILES:-5}"

DEFAULT_LOG_FILES=(
  "${MONITORING_HOME}/logs/alloy.log"
  "${MONITORING_HOME}/logs/node-exporter.log"
  "${MONITORING_HOME}/gpu-metrics.log"
)

log_files=("$@")
if [ "${#log_files[@]}" -eq 0 ]; then
  log_files=("${DEFAULT_LOG_FILES[@]}")
fi

file_size() {
  if stat -c '%s' "$1" >/dev/null 2>&1; then
    stat -c '%s' "$1"
    return
  fi
  stat -f '%z' "$1"
}

rotate_file() {
  local file="$1"

  if [ ! -f "$file" ]; then
    return 0
  fi

  local size
  size="$(file_size "$file")"
  if [ "$size" -lt "$MAX_BYTES" ]; then
    return 0
  fi

  local index
  for ((index = MAX_FILES - 1; index >= 1; index--)); do
    if [ -f "${file}.${index}" ]; then
      mv "${file}.${index}" "${file}.$((index + 1))"
    fi
  done

  # copytruncate keeps long-running user-space exporters writing to the same file handle.
  cp -p "$file" "${file}.1"
  : > "$file"
  printf '[OK] rotated %s size=%s max_bytes=%s max_files=%s\n' "$file" "$size" "$MAX_BYTES" "$MAX_FILES"
}

for file in "${log_files[@]}"; do
  rotate_file "$file"
done
