#!/usr/bin/env bash
set -euo pipefail

API_BASE_URL="${API_BASE_URL:-http://127.0.0.1:8080}"
PROMETHEUS_URL="${PROMETHEUS_URL:-http://127.0.0.1:9090}"
GRAFANA_URL="${GRAFANA_URL:-http://127.0.0.1:3000}"
LOKI_URL="${LOKI_URL:-http://127.0.0.1:3100}"
MONITORING_DIR="${MONITORING_DIR:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)}"
CURL_ERR_FILE=

failures=0

ok() {
  printf '[OK] %s\n' "$1"
}

warn() {
  printf '[WARN] %s\n' "$1"
}

fail() {
  printf '[FAIL] %s\n' "$1"
  failures=$((failures + 1))
}

ensure_curl_err_file() {
  if [[ -n "$CURL_ERR_FILE" && -f "$CURL_ERR_FILE" ]]; then
    return
  fi
  CURL_ERR_FILE=$(mktemp /tmp/bukae-monitoring-smoke-curl.XXXXXX)
}

cleanup_curl_err_file() {
  if [[ -n "$CURL_ERR_FILE" ]]; then
    rm -f "$CURL_ERR_FILE"
  fi
}

require_command() {
  if ! command -v "$1" >/dev/null 2>&1; then
    fail "required command missing: $1"
  fi
}

require_file() {
  local name="$1"
  local path="$2"

  if [[ -f "$path" ]]; then
    ok "$name exists: $path"
  else
    fail "$name missing: $path"
  fi
}

require_file_contains() {
  local name="$1"
  local path="$2"
  local needle="$3"

  if [[ ! -f "$path" ]]; then
    fail "$name file missing: $path"
    return
  fi
  if grep -Fq "$needle" "$path"; then
    ok "$name contains expected marker"
  else
    fail "$name missing marker: $needle"
  fi
}

require_file_not_contains() {
  local name="$1"
  local path="$2"
  local needle="$3"

  if [[ ! -f "$path" ]]; then
    fail "$name file missing: $path"
    return
  fi
  if grep -Fq "$needle" "$path"; then
    fail "$name contains forbidden marker: $needle"
  else
    ok "$name excludes forbidden marker"
  fi
}

http_contains() {
  local name="$1"
  local url="$2"
  local needle="$3"

  local body
  ensure_curl_err_file
  if ! body="$(curl -fsS --max-time 5 "$url" 2>"$CURL_ERR_FILE")"; then
    fail "$name unreachable: $url ($(cat "$CURL_ERR_FILE"))"
    return
  fi
  if [[ "$body" == *"$needle"* ]]; then
    ok "$name reachable"
  else
    fail "$name response did not contain expected marker: $needle"
  fi
}

now_utc() {
  date -u '+%Y-%m-%dT%H:%M:%SZ'
}

redact_loki_body() {
  local value="$1"
  if [[ -z "$value" ]]; then
    printf 'UNKNOWN'
    return
  fi
  value="$(printf '%s' "$value" | tr '\r\n' ' ' | sed -E \
    -e 's#(token|password|secret|authorization)[=:][^ ,;]*#\1=REDACTED#gI' \
    -e 's#https?://[^ ]+#URL_REDACTED#gI' \
    -e 's#([?&][A-Za-z0-9_.-]+)=([^& ]*)#\1=REDACTED#g' \
    -e 's#[A-Za-z0-9_-]{20,}#ID_REDACTED#g')"
  value="$(printf '%s' "$value" | tr -c '[:alnum:] .,:;_=-' '?' | cut -c1-160)"
  if [[ -n "$value" ]]; then
    printf '%s' "$value"
  else
    printf 'UNKNOWN'
  fi
}

probe_loki_readiness() {
  local body_file
  ensure_curl_err_file
  body_file="$(mktemp /tmp/bukae-loki-ready.XXXXXX)"
  if LOKI_HTTP_STATUS="$(curl -sS -o "$body_file" -w '%{http_code}' --max-time 5 "$LOKI_URL/ready" 2>"$CURL_ERR_FILE")"; then
    :
  else
    LOKI_HTTP_STATUS=000
  fi
  if [[ ! "$LOKI_HTTP_STATUS" =~ ^[0-9]{3}$ ]]; then
    LOKI_HTTP_STATUS=000
  fi
  LOKI_RESPONSE_BODY="$(cat "$body_file" 2>/dev/null || true)"
  rm -f "$body_file"
  if [[ "$LOKI_RESPONSE_BODY" == *ready* ]]; then
    LOKI_READY_MARKER_PRESENT=true
  else
    LOKI_READY_MARKER_PRESENT=false
  fi
}

docker_diagnostics_available() {
  command -v docker >/dev/null 2>&1 && command -v sudo >/dev/null 2>&1 && sudo -n true >/dev/null 2>&1
}

log_category_count() {
  local logs="$1"
  local category="$2"
  local pattern count
  case "$category" in
    ring) pattern='ring' ;;
    ingester) pattern='ingester' ;;
    compactor) pattern='compactor' ;;
    scheduler) pattern='scheduler' ;;
    storage) pattern='storage' ;;
    permission) pattern='permission|denied' ;;
    timeout) pattern='timeout|timed out' ;;
    failed) pattern='failed|error' ;;
    *) printf 'UNKNOWN'; return ;;
  esac
  count="$(printf '%s' "$logs" | grep -Eic "$pattern" || true)"
  printf '%s' "$count"
}

capture_loki_snapshot() {
  local state="$1"
  local status="$2"
  local marker="$3"
  local body="$4"
  local elapsed="$5"
  local excerpt service container stats logs logs_available
  local running exit_code started_at restart_count oom_killed health
  local cpu_percent memory_usage memory_percent

  excerpt="$(redact_loki_body "$body")"
  printf 'LOKI_READINESS state=%s observed_at_utc=%s readiness_url=%s http_status=%s ready_marker_present=%s elapsed_seconds=%s\n' \
    "$state" "$(now_utc)" "$LOKI_URL/ready" "$status" "$marker" "$elapsed"
  printf 'LOKI_READINESS_BODY ready_marker=%s body_excerpt=%s\n' "$marker" "$excerpt"

  service=
  container=
  stats=
  logs=
  logs_available=false
  if docker_diagnostics_available; then
    service="$(sudo docker inspect --format '{{.State.Running}}|{{.State.ExitCode}}' bukae-loki 2>/dev/null || true)"
    container="$(sudo docker inspect --format '{{.State.StartedAt}}|{{.RestartCount}}|{{.State.OOMKilled}}|{{if .State.Health}}{{.State.Health.Status}}{{else}}UNKNOWN{{end}}' bukae-loki 2>/dev/null || true)"
    stats="$(sudo docker stats --no-stream --format '{{.CPUPerc}}|{{.MemUsage}}|{{.MemPerc}}' bukae-loki 2>/dev/null || true)"
    if logs="$(sudo docker logs --since 30s --tail 200 bukae-loki 2>/dev/null)"; then
      logs_available=true
    fi
  fi

  if [[ "$service" == *'|'* ]]; then
    IFS='|' read -r running exit_code <<< "$service"
    printf 'LOKI_SERVICE name=bukae-loki running=%s exit_code=%s\n' "$running" "$exit_code"
  else
    printf 'LOKI_SERVICE name=UNKNOWN running=UNKNOWN exit_code=UNKNOWN\n'
  fi
  if [[ "$container" == *'|'* ]]; then
    IFS='|' read -r started_at restart_count oom_killed health <<< "$container"
    printf 'LOKI_CONTAINER started_at=%s restart_count=%s oom_killed=%s health=%s\n' \
      "$started_at" "$restart_count" "$oom_killed" "$health"
  else
    printf 'LOKI_CONTAINER started_at=UNKNOWN restart_count=UNKNOWN oom_killed=UNKNOWN health=UNKNOWN\n'
  fi
  if [[ "$stats" == *'|'* ]]; then
    IFS='|' read -r cpu_percent memory_usage memory_percent <<< "$stats"
    memory_usage="$(printf '%s' "$memory_usage" | tr ' ' '_')"
    printf 'LOKI_RESOURCES cpu_percent=%s memory_usage=%s memory_percent=%s\n' \
      "$cpu_percent" "$memory_usage" "$memory_percent"
  else
    printf 'LOKI_RESOURCES cpu_percent=UNKNOWN memory_usage=UNKNOWN memory_percent=UNKNOWN\n'
  fi
  if [[ "$logs_available" == true ]]; then
    printf 'LOKI_LOG_SUMMARY ring=%s ingester=%s compactor=%s scheduler=%s storage=%s permission=%s timeout=%s failed=%s\n' \
      "$(log_category_count "$logs" ring)" \
      "$(log_category_count "$logs" ingester)" \
      "$(log_category_count "$logs" compactor)" \
      "$(log_category_count "$logs" scheduler)" \
      "$(log_category_count "$logs" storage)" \
      "$(log_category_count "$logs" permission)" \
      "$(log_category_count "$logs" timeout)" \
      "$(log_category_count "$logs" failed)"
  else
    printf 'LOKI_LOG_SUMMARY ring=UNKNOWN ingester=UNKNOWN compactor=UNKNOWN scheduler=UNKNOWN storage=UNKNOWN permission=UNKNOWN timeout=UNKNOWN failed=UNKNOWN\n'
  fi
}

check_loki_readiness() {
  local started now elapsed attempt
  started="$(date +%s)"
  probe_loki_readiness
  if [[ "$LOKI_HTTP_STATUS" == 200 && "$LOKI_READY_MARKER_PRESENT" == true ]]; then
    printf 'LOKI_READINESS state=HEALTHY observed_at_utc=%s readiness_url=%s http_status=200 ready_marker_present=true elapsed_seconds=0\n' \
      "$(now_utc)" "$LOKI_URL/ready"
    return 0
  fi

  capture_loki_snapshot OBSERVING "$LOKI_HTTP_STATUS" "$LOKI_READY_MARKER_PRESENT" "$LOKI_RESPONSE_BODY" 0
  for attempt in 1 2 3 4 5 6; do
    sleep 5
    probe_loki_readiness
    now="$(date +%s)"
    elapsed=$((now - started))
    if (( elapsed > 30 )); then
      elapsed=30
    fi
    if [[ "$LOKI_HTTP_STATUS" == 200 && "$LOKI_READY_MARKER_PRESENT" == true ]]; then
      capture_loki_snapshot RECOVERED "$LOKI_HTTP_STATUS" "$LOKI_READY_MARKER_PRESENT" "$LOKI_RESPONSE_BODY" "$elapsed"
      warn 'LOKI readiness recovered'
      return 0
    fi
  done
  capture_loki_snapshot TERMINAL_FAILURE "$LOKI_HTTP_STATUS" "$LOKI_READY_MARKER_PRESENT" "$LOKI_RESPONSE_BODY" 30
  fail 'Loki readiness failed after bounded observation'
  return 1
}

http_status_in() {
  local name="$1"
  local url="$2"
  shift 2
  local expected=("$@")

  local status
  status="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 5 "$url" || true)"
  for candidate in "${expected[@]}"; do
    if [[ "$status" == "$candidate" ]]; then
      ok "$name returned expected HTTP $status"
      return
    fi
  done
  fail "$name returned unexpected HTTP $status; expected one of: ${expected[*]}"
}

query_prometheus() {
  local query="$1"
  local body
  if ! body="$(curl -G -fsS --max-time 5 "$PROMETHEUS_URL/api/v1/query" --data-urlencode "query=$query")"; then
    fail "Prometheus query failed: $query"
    return
  fi
  if [[ "$body" == *'"status":"success"'* ]]; then
    ok "Prometheus query success: $query"
  else
    fail "Prometheus query did not return success: $query"
  fi
}

query_loki() {
  local query="$1"
  local body
  if ! body="$(curl -G -fsS --max-time 5 "$LOKI_URL/loki/api/v1/query" --data-urlencode "query=$query")"; then
    fail "Loki query failed: $query"
    return
  fi
  if [[ "$body" == *'"status":"success"'* ]]; then
    ok "Loki query success: $query"
  else
    fail "Loki query did not return success: $query"
  fi
}

query_loki_worker_observability() {
  local query='sum(count_over_time({service="bukae-ai-worker",host_role="api",source="docker",log_type="worker"}[5m]))'
  local body count

  if ! body="$(curl -G -fsS --max-time 5 "$LOKI_URL/loki/api/v1/query" --data-urlencode "query=$query")"; then
    warn 'AI_WORKER_LOG_OBSERVABILITY=BLOCKED reason=LOKI_TRANSPORT'
    return 0
  fi

  if ! count="$(printf '%s' "$body" | jq -er '
    if .status == "success"
      and (.data.resultType == "vector")
      and (.data.result | type == "array" and length == 1)
      and (.data.result[0].value | type == "array" and length == 2)
      and (.data.result[0].value[1] | type == "string")
      and (.data.result[0].value[1] | test("^(0|[1-9][0-9]*)$"))
    then .data.result[0].value[1]
    else error("invalid worker observability result")
    end
  ' 2>/dev/null)"; then
    warn 'AI_WORKER_LOG_OBSERVABILITY=BLOCKED reason=LOKI_QUERY'
    return 0
  fi

  if [[ "$count" == 0 ]]; then
    warn 'AI_WORKER_LOG_OBSERVABILITY=BLOCKED reason=WORKER_LOG_STREAM_ABSENT'
  else
    ok 'AI_WORKER_LOG_OBSERVABILITY=PASS'
  fi
  return 0
}

check_api_docker_log_rotation() {
  if ! command -v docker >/dev/null 2>&1; then
    warn "docker command missing; skipping API Docker log rotation check"
    return
  fi
  if ! sudo -n true >/dev/null 2>&1; then
    warn "passwordless sudo unavailable; skipping API Docker log rotation check"
    return
  fi

  local log_config
  log_config="$(sudo docker inspect \
    --format '{{.HostConfig.LogConfig.Type}} {{index .HostConfig.LogConfig.Config "max-size"}} {{index .HostConfig.LogConfig.Config "max-file"}}' \
    bukae-api-server 2>/dev/null || true)"
  if [[ "$log_config" == "json-file "* ]] && [[ "$log_config" != "json-file <no value> <no value>" ]]; then
    ok "API Docker log rotation configured: $log_config"
  else
    fail "API Docker log rotation is not configured: ${log_config:-container not found}"
  fi
}

main() {
  ensure_curl_err_file
  trap cleanup_curl_err_file EXIT

  require_command curl
  if (( failures > 0 )); then
    exit "$failures"
  fi

  require_file "Operations dashboard" "$MONITORING_DIR/grafana/dashboards/bukae-overview.json"
  require_file "Logs dashboard" "$MONITORING_DIR/grafana/dashboards/bukae-logs.json"
  require_file "Failure investigation dashboard" "$MONITORING_DIR/grafana/dashboards/bukae-failure-investigation.json"
  require_file "Product funnel dashboard" "$MONITORING_DIR/grafana/dashboards/bukae-product-funnel.json"
  require_file "AI cost and quality dashboard" "$MONITORING_DIR/grafana/dashboards/bukae-ai-quality.json"
  require_file_contains "Alloy Nginx access log source" "$MONITORING_DIR/alloy/api.alloy" "/var/log/nginx/monitoring_access.log"
  require_file_contains "Alloy Nginx error log source" "$MONITORING_DIR/alloy/api.alloy" "/var/log/nginx/monitoring_error.log"
  require_file_contains "Alloy Nginx Docker mount" "$MONITORING_DIR/docker-compose.yml" "/var/log/nginx:/var/log/nginx:ro"
  require_file_contains "Failure dashboard queue timeout title" "$MONITORING_DIR/grafana/dashboards/bukae-failure-investigation.json" "Generation Queue Timeouts (terminal S2S)"
  require_file_contains "Failure dashboard processing timeout title" "$MONITORING_DIR/grafana/dashboards/bukae-failure-investigation.json" "Generation Processing Timeouts (final STC)"
  require_file_contains "Failure dashboard deadline timeout title" "$MONITORING_DIR/grafana/dashboards/bukae-failure-investigation.json" "Generation Deadline Timeouts (STCLOSE)"
  require_file_contains "Failure dashboard queue timeout query" "$MONITORING_DIR/grafana/dashboards/bukae-failure-investigation.json" "generation_queue_timeout"
  require_file_contains "Failure dashboard processing timeout query" "$MONITORING_DIR/grafana/dashboards/bukae-failure-investigation.json" "generation_processing_timeout"
  require_file_contains "Failure dashboard deadline timeout query" "$MONITORING_DIR/grafana/dashboards/bukae-failure-investigation.json" "generation_deadline_timeout"
  require_file_not_contains "Overview dashboard timeout placement" "$MONITORING_DIR/grafana/dashboards/bukae-overview.json" "bukae_reference_guide_generation_timeout_total"

  http_contains "API liveness" "$API_BASE_URL/actuator/health/liveness" '"status":"UP"'
  http_contains "Prometheus readiness" "$PROMETHEUS_URL/-/ready" 'Prometheus Server is Ready'
  http_contains "Grafana health" "$GRAFANA_URL/api/health" '"database"'
  if ! check_loki_readiness; then
    :
  fi
  http_status_in "Spring admin monitoring guard" "$API_BASE_URL/admin/monitoring" 401 403

  query_prometheus 'up{job="api-server"}'
  query_prometheus 'up{job="gpu-node"}'
  query_prometheus 'up{job="bukae-ai-worker"}'
  query_prometheus 'bukae_product_events_window_total or vector(0)'
  query_prometheus 'bukae_ai_events_window_total or vector(0)'
  query_prometheus 'bukae_ai_estimated_cost_usd_window_total or vector(0)'
  query_prometheus 'bukae_ai_latency_ms_percentile_window or vector(0)'
  query_prometheus 'bukae_reference_guide_generation_timeout_total{source="generation",failure_category="generation_queue_timeout"}'
  query_prometheus 'bukae_reference_guide_generation_timeout_total{source="generation",failure_category="generation_processing_timeout"}'
  query_prometheus 'bukae_reference_guide_generation_timeout_total{source="generation",failure_category="generation_deadline_timeout"}'
  query_prometheus '100 * (1 - max(node_filesystem_avail_bytes{job="api-node",mountpoint="/",fstype!~"tmpfs|overlay|squashfs"}) / clamp_min(max(node_filesystem_size_bytes{job="api-node",mountpoint="/",fstype!~"tmpfs|overlay|squashfs"}), 1))'
  query_prometheus 'container_memory_working_set_bytes{job="api-cadvisor",name=~".*bukae-api-server.*"} or container_memory_working_set_bytes{job="api-cadvisor",container_label_com_docker_compose_service="bukae-api-server"} or container_memory_working_set_bytes{job="api-cadvisor",container_label_org_label_schema_name="bukae-api-server"}'
  query_loki 'sum(count_over_time({service="api-server"}[5m]))'
  query_loki 'sum(count_over_time({service="monitoring"}[5m]))'
  query_loki 'sum(count_over_time({service="nginx"}[5m]))'
  query_loki_worker_observability
  check_api_docker_log_rotation

  if (( failures > 0 )); then
    printf '[RESULT] monitoring smoke failed: failures=%s\n' "$failures"
    exit "$failures"
  fi

  printf '[RESULT] monitoring smoke passed\n'
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  main "$@"
fi
