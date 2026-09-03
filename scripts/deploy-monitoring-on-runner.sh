#!/usr/bin/env bash
set -euo pipefail

[[ "$(id -u)" == 0 ]] || { echo 'MONITORING_DEPLOY=BLOCKED reason=root_required' >&2; exit 1; }
[[ "$#" == 0 ]] || { echo 'MONITORING_DEPLOY=BLOCKED reason=arguments' >&2; exit 1; }

readonly STAGED_DIR=/var/tmp/bukae-monitoring-staged
readonly MONITORING_DIR=/usr/local/lib/bukae/monitoring
readonly COMPOSE_ENV=/etc/bukae-monitoring/compose.env
readonly COMPOSE_FILE="$MONITORING_DIR/docker-compose.yml"

readonly -a REQUIRED_FILES=(
  docker-compose.yml
  smoke-check.sh
  prometheus/prometheus.yml
  prometheus/rules/bukae-alerts.yml
  loki/loki.yml
  alloy/api.alloy
  grafana/provisioning/dashboards/bukae.yml
  grafana/provisioning/datasources/prometheus.yml
  grafana/provisioning/datasources/loki.yml
  grafana/dashboards/bukae-overview.json
  grafana/dashboards/bukae-logs.json
  grafana/dashboards/bukae-failure-investigation.json
  grafana/dashboards/bukae-product-funnel.json
  grafana/dashboards/bukae-ai-quality.json
)

[[ -f "$COMPOSE_ENV" ]] || { echo 'MONITORING_DEPLOY=BLOCKED reason=compose_env_missing' >&2; exit 1; }
[[ "$(stat -c '%u:%g:%a' "$COMPOSE_ENV")" == '0:0:600' ]] || {
  echo 'MONITORING_DEPLOY=BLOCKED reason=compose_env_metadata' >&2
  exit 1
}

for relative_path in "${REQUIRED_FILES[@]}"; do
  source_path="$STAGED_DIR/$relative_path"
  [[ -f "$source_path" && ! -L "$source_path" ]] || {
    echo "MONITORING_DEPLOY=BLOCKED reason=staged_asset_missing asset=$relative_path" >&2
    exit 1
  }
done

install -d -o root -g root -m 0750 "$MONITORING_DIR"
for relative_path in "${REQUIRED_FILES[@]}"; do
  source_path="$STAGED_DIR/$relative_path"
  destination="$MONITORING_DIR/$relative_path"
  install -d -o root -g root -m 0750 "$(dirname "$destination")"
  mode=0640
  [[ "$relative_path" == smoke-check.sh ]] && mode=0750
  install -o root -g root -m "$mode" "$source_path" "$destination"
  [[ "$(sha256sum "$source_path" | awk '{print $1}')" == "$(sha256sum "$destination" | awk '{print $1}')" ]] || {
    echo "MONITORING_DEPLOY=BLOCKED reason=asset_digest asset=$relative_path" >&2
    exit 1
  }
done

docker compose --env-file "$COMPOSE_ENV" --project-name bukae-monitoring --file "$COMPOSE_FILE" config -q
docker compose --env-file "$COMPOSE_ENV" --project-name bukae-monitoring --file "$COMPOSE_FILE" up -d

for attempt in $(seq 1 30); do
  if curl -fsS --max-time 3 http://127.0.0.1:9090/-/ready | grep -Fq 'Prometheus Server is Ready' \
      && curl -fsS --max-time 3 http://127.0.0.1:3100/ready | grep -qi ready \
      && curl -fsS --max-time 3 http://127.0.0.1:3000/api/health | grep -Fq '"database"'; then
    echo 'MONITORING_DEPLOY=PASS'
    exit 0
  fi
  sleep 2
done

echo 'MONITORING_DEPLOY=BLOCKED reason=health' >&2
exit 1
