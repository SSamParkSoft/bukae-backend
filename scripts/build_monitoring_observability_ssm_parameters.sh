#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
MAX_SSM_COMMAND_CHARS=4096
MAX_SSM_PARAMETERS_JSON_BYTES=48000
MAX_SSM_COMMANDS=50

for required_command in base64 gzip jq sha256sum; do
  command -v "$required_command" >/dev/null 2>&1 || { echo "missing $required_command" >&2; exit 1; }
done

ALLOY_SOURCE="$ROOT_DIR/ops/monitoring/alloy/api.alloy"
DASHBOARD_SOURCE="$ROOT_DIR/ops/monitoring/grafana/dashboards/bukae-failure-investigation.json"
SMOKE_SOURCE="$ROOT_DIR/ops/monitoring/smoke-check.sh"
for source_file in "$ALLOY_SOURCE" "$DASHBOARD_SOURCE" "$SMOKE_SOURCE"; do
  [[ -f "$source_file" ]] || { echo 'MONITORING_SSM_PAYLOAD=BLOCKED reason=SOURCE' >&2; exit 1; }
done

artifact_b64() { gzip -n -c < "$1" | base64 | tr -d '\r\n'; }
artifact_sha() { sha256sum "$1" | awk '{print $1}'; }

ALLOY_B64=$(artifact_b64 "$ALLOY_SOURCE")
DASHBOARD_B64=$(artifact_b64 "$DASHBOARD_SOURCE")
SMOKE_B64=$(artifact_b64 "$SMOKE_SOURCE")
ALLOY_SHA=$(artifact_sha "$ALLOY_SOURCE")
DASHBOARD_SHA=$(artifact_sha "$DASHBOARD_SOURCE")
SMOKE_SHA=$(artifact_sha "$SMOKE_SOURCE")

read -r -d '' RUNNER_TEMPLATE <<'RUNNER' || true
#!/usr/bin/env bash
set -Eeuo pipefail
STATE=PRE_INSTALL
CLEANUP_ONCE=0
TERMINAL_EMITTED=0
PHASE_DEADLINE_MONOTONIC=0
FORWARD_CUTOFF_MONOTONIC=0
LOCK_FD=9
RUN_DIR=$(mktemp -d /var/tmp/bukae-monitoring-observability.XXXXXX)
BACKUP_DIR="$RUN_DIR/backups"
mkdir -p "$BACKUP_DIR"
ALLOY_DEST=/home/ubuntu/monitoring/alloy/api.alloy
DASHBOARD_DEST=/home/ubuntu/monitoring/grafana/dashboards/bukae-failure-investigation.json
SMOKE_DEST=/home/ubuntu/monitoring/smoke-check.sh
ALLOY_B64='__ALLOY_B64__'
DASHBOARD_B64='__DASHBOARD_B64__'
SMOKE_B64='__SMOKE_B64__'
ALLOY_SHA='__ALLOY_SHA__'
DASHBOARD_SHA='__DASHBOARD_SHA__'
SMOKE_SHA='__SMOKE_SHA__'

monotonic_now() { date +%s; }
emit_delivery() {
  [[ "$TERMINAL_EMITTED" == 0 ]] || return
  printf '%s\n' "$1"
  TERMINAL_EMITTED=1
}
cleanup_preinstall() {
  rm -rf "$RUN_DIR" >/dev/null 2>&1 || true
  flock -u "$LOCK_FD" || true
  exec 9>&- || true
}
restore_all() {
  local artifact dest backup metadata current
  for artifact in alloy dashboard smoke; do
    case "$artifact" in
      alloy) dest="$ALLOY_DEST" ;;
      dashboard) dest="$DASHBOARD_DEST" ;;
      smoke) dest="$SMOKE_DEST" ;;
    esac
    backup="$BACKUP_DIR/$artifact"
    metadata="$BACKUP_DIR/$artifact.meta"
    timeout --signal=TERM 30 sudo cp -p "$backup" "$dest" || return 1
    current=$(timeout --signal=TERM 30 sudo stat -c '%u:%g:%a' "$dest") || return 1
    [[ "$current" == "$(cat "$metadata")" ]] || return 1
  done
  [[ "$(timeout --signal=TERM 30 sudo sha256sum "$ALLOY_DEST" | awk '{print $1}')" == "$ALLOY_BACKUP_SHA" ]] || return 1
  [[ "$(timeout --signal=TERM 30 sudo sha256sum "$DASHBOARD_DEST" | awk '{print $1}')" == "$DASHBOARD_BACKUP_SHA" ]] || return 1
  [[ "$(timeout --signal=TERM 30 sudo sha256sum "$SMOKE_DEST" | awk '{print $1}')" == "$SMOKE_BACKUP_SHA" ]] || return 1
}
rollback_and_exit() {
  local reason="$1"
  if restore_all; then
    printf '%s\n' 'MONITORING_ROLLBACK_INTEGRITY=PASS'
    if [[ "$reason" == ALLOY_RECREATE ]]; then
      if timeout --signal=TERM 40 sudo docker compose --project-name bukae-monitoring --file /home/ubuntu/monitoring/docker-compose.yml up -d --no-deps --force-recreate alloy-api; then
        emit_delivery 'MONITORING_DELIVERY=FAILED reason=ALLOY_RECREATE rollback=RESTORED'
      else
        emit_delivery 'MONITORING_DELIVERY=FAILED reason=ROLLBACK_RESTART'
      fi
    else
      emit_delivery "MONITORING_DELIVERY=FAILED reason=$reason"
    fi
  else
    printf '%s\n' 'MONITORING_ROLLBACK_INTEGRITY=FAILED'
    emit_delivery 'MONITORING_DELIVERY=FAILED reason=ROLLBACK_INTEGRITY'
  fi
  exit 1
}
cleanup_once() {
  [[ "$CLEANUP_ONCE" == 0 ]] || return
  CLEANUP_ONCE=1
  trap - INT TERM ERR EXIT
  if [[ "$TERMINAL_EMITTED" == 1 ]]; then cleanup_preinstall; return; fi
  case "$STATE" in
    PRE_INSTALL) emit_delivery 'MONITORING_DELIVERY=FAILED reason=PROVENANCE'; cleanup_preinstall ;;
    *) rollback_and_exit INSTALL ;;
  esac
}
trap 'cleanup_once; exit 1' INT TERM ERR
trap 'cleanup_once' EXIT
run_phase() {
  local remaining
  remaining=$((PHASE_DEADLINE_MONOTONIC - $(monotonic_now)))
  [[ "$remaining" -gt 0 ]] || return 124
  timeout --signal=TERM "$remaining" "$@"
}
phase_fail() { [[ "$STATE" == PRE_INSTALL ]] && { emit_delivery 'MONITORING_DELIVERY=FAILED reason=PROVENANCE'; cleanup_preinstall; exit 1; }; rollback_and_exit INSTALL; }
require_forward_budget() {
  [[ "$(monotonic_now)" -lt "$FORWARD_CUTOFF_MONOTONIC" ]] || phase_fail
}

exec 9>/var/lock/bukae-monitoring-deploy.lock
flock -w 15 9 || { emit_delivery 'MONITORING_DELIVERY=FAILED reason=LOCK'; exit 1; }
ALLOY_SOCKET_SOURCE=$(timeout --signal=TERM 5 sudo docker inspect --format '{{range .Mounts}}{{if eq .Destination "/var/run/docker.sock"}}{{.Source}}{{end}}{{end}}' bukae-alloy-api 2>/dev/null || true)
AI_WORKER_NAME=$(timeout --signal=TERM 5 sudo docker ps --filter 'name=^/bukae-ai-worker$' --format '{{.Names}}' 2>/dev/null || true)
if [[ "$ALLOY_SOCKET_SOURCE" != /var/run/docker.sock ]]; then
  printf '%s\n' 'ALLOY_AI_WORKER_SOCKET_PROOF=BLOCKED reason=ALLOY_SOCKET_MOUNT_MISSING'
  emit_delivery 'MONITORING_DELIVERY=SKIPPED reason=SAME_SOCKET_NOT_PROVEN'
  exit 0
fi
if [[ "$AI_WORKER_NAME" != bukae-ai-worker ]]; then
  printf '%s\n' 'ALLOY_AI_WORKER_SOCKET_PROOF=BLOCKED reason=WORKER_NOT_VISIBLE'
  emit_delivery 'MONITORING_DELIVERY=SKIPPED reason=SAME_SOCKET_NOT_PROVEN'
  exit 0
fi
printf '%s\n' 'ALLOY_AI_WORKER_SOCKET_PROOF=PASS'

FORWARD_CUTOFF_MONOTONIC=$(( $(monotonic_now) + 150 ))
PHASE_DEADLINE_MONOTONIC=$(( $(monotonic_now) + 30 ))
for artifact in alloy dashboard smoke; do
  require_forward_budget
  case "$artifact" in
    alloy) dest="$ALLOY_DEST"; payload="$ALLOY_B64"; expected_sha="$ALLOY_SHA"; mode=0644 ;;
    dashboard) dest="$DASHBOARD_DEST"; payload="$DASHBOARD_B64"; expected_sha="$DASHBOARD_SHA"; mode=0644 ;;
    smoke) dest="$SMOKE_DEST"; payload="$SMOKE_B64"; expected_sha="$SMOKE_SHA"; mode=0755 ;;
  esac
  run_phase sudo stat -c '%u:%g:%a' "$dest" > "$BACKUP_DIR/$artifact.meta" || phase_fail
  run_phase sudo cp -p "$dest" "$BACKUP_DIR/$artifact" || phase_fail
  backup_sha=$(run_phase sudo sha256sum "$dest" | awk '{print $1}') || phase_fail
  case "$artifact" in
    alloy) ALLOY_BACKUP_SHA="$backup_sha" ;;
    dashboard) DASHBOARD_BACKUP_SHA="$backup_sha" ;;
    smoke) SMOKE_BACKUP_SHA="$backup_sha" ;;
  esac
  run_phase sudo mktemp "$(dirname "$dest")/.${artifact}.XXXXXX" > "$BACKUP_DIR/$artifact.tmp" || phase_fail
  tmp=$(cat "$BACKUP_DIR/$artifact.tmp")
  printf '%s' "$payload" | base64 --decode | gzip -dc | sudo tee "$tmp" >/dev/null || phase_fail
  [[ "$(sudo sha256sum "$tmp" | awk '{print $1}')" == "$expected_sha" ]] || phase_fail
  owner_group=$(cut -d: -f1-2 "$BACKUP_DIR/$artifact.meta")
  run_phase sudo chmod "$mode" "$tmp" || phase_fail
  run_phase sudo chown "$owner_group" "$tmp" || phase_fail
done
printf '%s\n' 'MONITORING_ARTIFACT_SYNC=STAGED'
printf '%s\n' 'MONITORING_ARTIFACT_SYNC=STAGED_SHA256_VERIFIED'
STATE=INSTALLING
for artifact in alloy dashboard smoke; do
  require_forward_budget
  tmp=$(cat "$BACKUP_DIR/$artifact.tmp")
  case "$artifact" in alloy) dest="$ALLOY_DEST";; dashboard) dest="$DASHBOARD_DEST";; smoke) dest="$SMOKE_DEST";; esac
  run_phase sudo mv -f "$tmp" "$dest" || rollback_and_exit INSTALL
done
[[ "$(run_phase sudo sha256sum "$ALLOY_DEST" | awk '{print $1}')" == "$ALLOY_SHA" ]] || rollback_and_exit INSTALL
[[ "$(run_phase sudo sha256sum "$DASHBOARD_DEST" | awk '{print $1}')" == "$DASHBOARD_SHA" ]] || rollback_and_exit INSTALL
[[ "$(run_phase sudo sha256sum "$SMOKE_DEST" | awk '{print $1}')" == "$SMOKE_SHA" ]] || rollback_and_exit INSTALL
STATE=INSTALLED
printf '%s\n' 'MONITORING_ARTIFACT_SYNC=INSTALLED_SHA256_VERIFIED'
require_forward_budget
timeout --signal=TERM 15 sudo docker compose --project-name bukae-monitoring --file /home/ubuntu/monitoring/docker-compose.yml config -q || rollback_and_exit COMPOSE_CONFIG
STATE=RECREATE_STARTED
require_forward_budget
timeout --signal=TERM 40 sudo docker compose --project-name bukae-monitoring --file /home/ubuntu/monitoring/docker-compose.yml up -d --no-deps --force-recreate alloy-api || rollback_and_exit ALLOY_RECREATE
running=0
for attempt in $(seq 1 7); do
  [[ "$(timeout --signal=TERM 5 sudo docker inspect --format '{{.State.Running}}' bukae-alloy-api 2>/dev/null || true)" == true ]] && { running=1; break; }
  sleep 5
done
[[ "$running" == 1 ]] || rollback_and_exit ALLOY_RECREATE
emit_delivery 'MONITORING_DELIVERY=PASS'
rm -rf "$BACKUP_DIR" >/dev/null 2>&1 || true
set +e
sleep 30
if curl -fsS --max-time 5 http://127.0.0.1:3000/api/health >/dev/null 2>&1 && source "$SMOKE_DEST" && query_loki_worker_observability; then
  printf '%s\n' 'MONITORING_OBSERVABILITY=PASS'
else
  printf '%s\n' 'MONITORING_OBSERVABILITY=BLOCKED reason=LOKI_QUERY'
fi
exit 0
RUNNER

RUNNER=${RUNNER_TEMPLATE//__ALLOY_B64__/$ALLOY_B64}
RUNNER=${RUNNER//__DASHBOARD_B64__/$DASHBOARD_B64}
RUNNER=${RUNNER//__SMOKE_B64__/$SMOKE_B64}
RUNNER=${RUNNER//__ALLOY_SHA__/$ALLOY_SHA}
RUNNER=${RUNNER//__DASHBOARD_SHA__/$DASHBOARD_SHA}
RUNNER=${RUNNER//__SMOKE_SHA__/$SMOKE_SHA}
RUNNER_B64=$(printf '%s' "$RUNNER" | gzip -n -c | base64 | tr -d '\r\n')

commands=('set -euo pipefail' 'RUNNER_B64_FILE=$(mktemp /var/tmp/bukae-monitoring-runner.XXXXXX)')
for ((offset=0; offset<${#RUNNER_B64}; offset+=3000)); do
  commands+=("printf '%s' '${RUNNER_B64:offset:3000}' >> \"\$RUNNER_B64_FILE\"")
done
commands+=(
  'RUNNER_FILE=${RUNNER_B64_FILE}.sh'
  'base64 --decode "$RUNNER_B64_FILE" | gzip -dc > "$RUNNER_FILE"'
  'chmod 0700 "$RUNNER_FILE"'
  'if timeout --signal=TERM 290 sudo bash "$RUNNER_FILE"; then runner_status=0; else runner_status=$?; fi'
  'rm -f "$RUNNER_B64_FILE" "$RUNNER_FILE"; exit "$runner_status"'
)

(( ${#commands[@]} <= MAX_SSM_COMMANDS )) || { echo 'MONITORING_SSM_PAYLOAD=BLOCKED reason=COMMAND_COUNT' >&2; exit 1; }
for command_line in "${commands[@]}"; do
  (( ${#command_line} <= MAX_SSM_COMMAND_CHARS )) || { echo 'MONITORING_SSM_PAYLOAD=BLOCKED reason=COMMAND_SIZE' >&2; exit 1; }
done
payload=$(jq -cn --argjson commands "$(printf '%s\n' "${commands[@]}" | jq -R . | jq -s .)" '{commands:$commands, executionTimeout:["360"]}')
[[ "$(printf '%s' "$payload" | wc -c | tr -d ' ')" -le "$MAX_SSM_PARAMETERS_JSON_BYTES" ]] || { echo 'MONITORING_SSM_PAYLOAD=BLOCKED reason=JSON_SIZE' >&2; exit 1; }
jq -e 'all(.commands[]; type == "string" and length <= 4096)' <<<"$payload" >/dev/null || { echo 'MONITORING_SSM_PAYLOAD=BLOCKED reason=COMMAND_SIZE' >&2; exit 1; }
printf '%s\n' "$payload"
