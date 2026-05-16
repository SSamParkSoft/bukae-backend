#!/usr/bin/env bash
set -euo pipefail

BASE_DIR="${BASE_DIR:-/home/bukae/monitoring}"
PYTHON="${PYTHON:-/home/bukae/miniconda3/envs/bukae-ai/bin/python}"
API_HOST="${API_HOST:-43.201.144.113}"
API_KEY="${API_KEY:-/home/bukae/.ssh/bukae-API.pem}"
NODE_EXPORTER_VERSION="${NODE_EXPORTER_VERSION:-1.8.2}"
NODE_EXPORTER_PORT="${NODE_EXPORTER_PORT:-9100}"
NODE_EXPORTER_BIN="${NODE_EXPORTER_BIN:-${BASE_DIR}/bin/node_exporter}"
NODE_EXPORTER_LOG="${NODE_EXPORTER_LOG:-${BASE_DIR}/logs/node-exporter.log}"
GPU_EXPORTER_LOG="${GPU_EXPORTER_LOG:-${BASE_DIR}/gpu-metrics.log}"
ROTATE_LOGS_SCRIPT="${ROTATE_LOGS_SCRIPT:-${BASE_DIR}/rotate-logs.sh}"

mkdir -p "${BASE_DIR}/bin" "${BASE_DIR}/logs"

if [ -x "${ROTATE_LOGS_SCRIPT}" ]; then
  "${ROTATE_LOGS_SCRIPT}" "${NODE_EXPORTER_LOG}" "${GPU_EXPORTER_LOG}"
fi

if [ ! -x "${NODE_EXPORTER_BIN}" ]; then
  tmp_dir="$(mktemp -d)"
  curl -fsSL \
    "https://github.com/prometheus/node_exporter/releases/download/v${NODE_EXPORTER_VERSION}/node_exporter-${NODE_EXPORTER_VERSION}.linux-amd64.tar.gz" \
    -o "${tmp_dir}/node_exporter.tar.gz"
  tar -xzf "${tmp_dir}/node_exporter.tar.gz" -C "${tmp_dir}"
  install -m 0755 \
    "${tmp_dir}/node_exporter-${NODE_EXPORTER_VERSION}.linux-amd64/node_exporter" \
    "${NODE_EXPORTER_BIN}"
  rm -rf "${tmp_dir}"
fi

if ! ss -ltn | grep -q "127.0.0.1:${NODE_EXPORTER_PORT}"; then
  nohup "${NODE_EXPORTER_BIN}" \
    --web.listen-address="127.0.0.1:${NODE_EXPORTER_PORT}" \
    --path.rootfs=/ \
    '--collector.filesystem.mount-points-exclude=^/(dev|proc|sys|var/lib/docker/.+|run/.+)($|/)' \
    >"${NODE_EXPORTER_LOG}" 2>&1 < /dev/null &
fi

if ! ss -ltn | grep -q "127.0.0.1:9400"; then
  nohup "${PYTHON}" "${BASE_DIR}/bin/bukae_gpu_metrics_exporter.py" \
    --host 127.0.0.1 \
    --port 9400 \
    >"${GPU_EXPORTER_LOG}" 2>&1 < /dev/null &
fi

if ! pgrep -f "ssh .*-R 0.0.0.0:19100:127.0.0.1:9100.*19400.*19808.*13100.*${API_HOST}" >/dev/null; then
  pkill -f "ssh .*19100.*19400.*19808.*${API_HOST}" 2>/dev/null || true
  ssh -fN \
    -o ExitOnForwardFailure=yes \
    -o ServerAliveInterval=30 \
    -o ServerAliveCountMax=3 \
    -o StrictHostKeyChecking=accept-new \
    -i "${API_KEY}" \
    -R 0.0.0.0:19100:127.0.0.1:9100 \
    -R 0.0.0.0:19400:127.0.0.1:9400 \
    -R 0.0.0.0:19808:127.0.0.1:9808 \
    -L 127.0.0.1:13100:127.0.0.1:3100 \
    "ubuntu@${API_HOST}"
fi
