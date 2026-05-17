#!/usr/bin/env bash
set -euo pipefail

BASE_DIR="/home/ubuntu/monitoring"
SERVICE_TEMPLATE="${BASE_DIR}/systemd/bukae-tcp-forwarder@.service"

sudo chmod 0755 "${BASE_DIR}/bukae_tcp_forwarder.py"
printf 'TARGET_PORT=8080\n' | sudo tee "${BASE_DIR}/forwarder-18080.env" >/dev/null
sudo install -m 0644 -o root -g root "${SERVICE_TEMPLATE}" /etc/systemd/system/bukae-tcp-forwarder@.service
sudo systemctl daemon-reload

for port in 18080 19100 19400 19808; do
  sudo systemctl enable --now "bukae-tcp-forwarder@${port}.service"
done
