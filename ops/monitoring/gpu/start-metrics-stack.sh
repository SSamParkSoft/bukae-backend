#!/usr/bin/env bash
set -euo pipefail

BASE_DIR="${BASE_DIR:-/home/bukae/monitoring}"
PYTHON="${PYTHON:-/home/bukae/miniconda3/envs/bukae-ai/bin/python}"
API_HOST="${API_HOST:-43.201.144.113}"
API_KEY="${API_KEY:-/home/bukae/.ssh/bukae-API.pem}"

if ! ss -ltn | grep -q "127.0.0.1:9400"; then
  nohup "${PYTHON}" "${BASE_DIR}/bin/bukae_gpu_metrics_exporter.py" \
    --host 127.0.0.1 \
    --port 9400 \
    >"${BASE_DIR}/gpu-metrics.log" 2>&1 < /dev/null &
fi

if ! pgrep -f "ssh .*19100.*19400.*19808.*13100.*${API_HOST}" >/dev/null; then
  pkill -f "ssh .*19100.*19400.*19808.*${API_HOST}" 2>/dev/null || true
  ssh -fN \
    -o ExitOnForwardFailure=yes \
    -o ServerAliveInterval=30 \
    -o ServerAliveCountMax=3 \
    -o StrictHostKeyChecking=accept-new \
    -i "${API_KEY}" \
    -R 0.0.0.0:19100:127.0.0.1:9400 \
    -R 0.0.0.0:19400:127.0.0.1:9400 \
    -R 0.0.0.0:19808:127.0.0.1:9808 \
    -L 127.0.0.1:13100:127.0.0.1:3100 \
    "ubuntu@${API_HOST}"
fi
