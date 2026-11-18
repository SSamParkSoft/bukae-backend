#!/usr/bin/env bash
set -euo pipefail
set +x

if ! command -v jq >/dev/null 2>&1; then
  echo "jq is required to build SSM parameters" >&2
  exit 1
fi

LOCAL_RUNNER_MODE=false
if [[ "$#" -eq 1 ]]; then
  API_IMAGE_REF="$1"
  if [[ ! "$API_IMAGE_REF" =~ ^[a-z0-9][a-z0-9._/-]*@sha256:[0-9a-f]{64}$ ]]; then
    echo "local-runner requires one immutable repository@sha256 image reference" >&2
    exit 1
  fi
  API_IMAGE="${API_IMAGE_REF%@sha256:*}"
  API_IMAGE_TAG="${API_IMAGE_REF##*@sha256:}"
  LOCAL_RUNNER_MODE=true
elif [[ "$#" -ne 0 ]]; then
  echo "usage: $0 [repository@sha256:<64hex>]" >&2
  exit 1
fi

ROOT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
if [[ "${BASH_SOURCE[0]}" == "/usr/local/sbin/bukae-deploy-api" ]]; then
  SMOKE_SOURCE="/usr/local/lib/bukae/monitoring/smoke-check.sh"
  AUTH_STATE_SOURCE="/usr/local/lib/bukae/auth-state/deploy.py"
else
  SMOKE_SOURCE="$ROOT_DIR/ops/monitoring/smoke-check.sh"
  AUTH_STATE_SOURCE="$ROOT_DIR/scripts/deploy-auth-state-on-runner.py"
fi
command -v sha256sum >/dev/null 2>&1 || { echo "sha256sum-required" >&2; exit 1; }
[[ -f "$SMOKE_SOURCE" ]] || { echo "tracked-smoke-source-missing" >&2; exit 1; }
SMOKE_SOURCE_SHA256=$(sha256sum "$SMOKE_SOURCE" | awk '{print $1}')
[[ "$SMOKE_SOURCE_SHA256" =~ ^[0-9a-f]{64}$ ]] || { echo "invalid-smoke-digest" >&2; exit 1; }

APP_AUTH_STATE_ENABLED="${APP_AUTH_STATE_ENABLED-false}"
case "$APP_AUTH_STATE_ENABLED" in
  true|false) ;;
  *) echo 'APP_AUTH_STATE_ENABLED must be exactly true or false' >&2; exit 1 ;;
esac
APP_FEEDBACK_ENABLED="${APP_FEEDBACK_ENABLED-false}"
case "$APP_FEEDBACK_ENABLED" in
  true|false) ;;
  *) echo 'APP_FEEDBACK_ENABLED must be exactly true or false' >&2; exit 1 ;;
esac
if [[ "$APP_FEEDBACK_ENABLED" == true && "$APP_AUTH_STATE_ENABLED" != true ]]; then
  echo 'APP_FEEDBACK_ENABLED requires APP_AUTH_STATE_ENABLED=true' >&2
  exit 1
fi
AUTH_STATE_SOURCE_SHA256=
if [[ "$APP_AUTH_STATE_ENABLED" == true ]]; then
  [[ -f "$AUTH_STATE_SOURCE" ]] || { echo 'tracked-auth-state-source-missing' >&2; exit 1; }
  AUTH_STATE_SOURCE_SHA256=$(sha256sum "$AUTH_STATE_SOURCE" | awk '{print $1}')
  [[ "$AUTH_STATE_SOURCE_SHA256" =~ ^[0-9a-f]{64}$ ]] || { echo 'invalid-auth-state-digest' >&2; exit 1; }
fi

BILLING_SLACK_WEBHOOK_URL="${BILLING_SLACK_WEBHOOK_URL:-}"
APP_TEMPORAL_PERSISTENCE_MAX_CONCURRENT_ACTIVITIES="${APP_TEMPORAL_PERSISTENCE_MAX_CONCURRENT_ACTIVITIES:-16}"

# MCP is opt-in. Preserve local-only hosts and accept absent keys while OFF;
# require complete activation inputs before any runtime command is executed.
MCP_ENABLED="${MCP_ENABLED-false}"
MCP_AUTH_ENABLED="${MCP_AUTH_ENABLED-false}"
MCP_IDEATION_READ_ENABLED="${MCP_IDEATION_READ_ENABLED-false}"
MCP_REFERENCE_CREATE_ENABLED="${MCP_REFERENCE_CREATE_ENABLED-false}"
MCP_ALLOWED_HOSTS="${MCP_ALLOWED_HOSTS-localhost:*,127.0.0.1:*}"
MCP_AUTH_ISSUER="${MCP_AUTH_ISSUER-}"
MCP_AUTH_RESOURCE="${MCP_AUTH_RESOURCE-}"
MCP_AUTH_SIGNING_KEY_JWK="${MCP_AUTH_SIGNING_KEY_JWK-}"
MCP_AUTH_ENCRYPTION_KEY="${MCP_AUTH_ENCRYPTION_KEY-}"
MCP_AUTH_PREVIOUS_PUBLIC_JWKS="${MCP_AUTH_PREVIOUS_PUBLIC_JWKS-}"
MCP_DCR_ENABLED="${MCP_DCR_ENABLED-false}"
MCP_DCR_MAX_BODY_BYTES="${MCP_DCR_MAX_BODY_BYTES-16384}"
MCP_DCR_PER_IP_PER_MINUTE="${MCP_DCR_PER_IP_PER_MINUTE-10}"
MCP_DCR_GLOBAL_PER_MINUTE="${MCP_DCR_GLOBAL_PER_MINUTE-60}"
MCP_DCR_MAX_CLIENTS="${MCP_DCR_MAX_CLIENTS-10000}"
mcp_variables=(
  MCP_ENABLED MCP_AUTH_ENABLED MCP_IDEATION_READ_ENABLED MCP_REFERENCE_CREATE_ENABLED MCP_ALLOWED_HOSTS MCP_AUTH_ISSUER MCP_AUTH_RESOURCE
  MCP_AUTH_SIGNING_KEY_JWK MCP_AUTH_ENCRYPTION_KEY MCP_AUTH_PREVIOUS_PUBLIC_JWKS
  MCP_DCR_ENABLED MCP_DCR_MAX_BODY_BYTES MCP_DCR_PER_IP_PER_MINUTE
  MCP_DCR_GLOBAL_PER_MINUTE MCP_DCR_MAX_CLIENTS
)
for variable_name in MCP_ENABLED MCP_AUTH_ENABLED MCP_IDEATION_READ_ENABLED MCP_REFERENCE_CREATE_ENABLED MCP_DCR_ENABLED; do
  case "${!variable_name}" in
    true|false) ;;
    *) echo "${variable_name} must be exactly true or false" >&2; exit 1 ;;
  esac
done
if [[ "$MCP_ENABLED" != "$MCP_AUTH_ENABLED" ]]; then
  echo 'MCP transport and authentication must be enabled together' >&2
  exit 1
fi
if [[ "$MCP_DCR_ENABLED" == true && "$MCP_AUTH_ENABLED" != true ]]; then
  echo 'DCR requires MCP transport and authentication' >&2
  exit 1
fi
# Bound configuration before generating commands, including while registration is OFF.
for variable_name in MCP_DCR_MAX_BODY_BYTES MCP_DCR_PER_IP_PER_MINUTE MCP_DCR_GLOBAL_PER_MINUTE MCP_DCR_MAX_CLIENTS; do
  variable_value=${!variable_name}
  case "$variable_name" in
    MCP_DCR_MAX_BODY_BYTES) dcr_maximum=65536 ;;
    MCP_DCR_MAX_CLIENTS) dcr_maximum=100000 ;;
    *) dcr_maximum=10000 ;;
  esac
  if [[ ! "$variable_value" =~ ^[1-9][0-9]{0,5}$ ]] || (( variable_value > dcr_maximum )); then
    echo "${variable_name} must be an integer between 1 and ${dcr_maximum}" >&2
    exit 1
  fi
done
if [[ "$MCP_ENABLED" == true ]]; then
  for variable_name in MCP_ALLOWED_HOSTS MCP_AUTH_ISSUER MCP_AUTH_RESOURCE MCP_AUTH_SIGNING_KEY_JWK MCP_AUTH_ENCRYPTION_KEY; do
    variable_value=${!variable_name}
    if [[ -z "${variable_value//[[:space:]]/}" ]]; then
      echo "Missing MCP activation input: ${variable_name}" >&2
      exit 1
    fi
  done
fi

required_variables=(
  "${mcp_variables[@]}" APP_AUTH_STATE_ENABLED APP_FEEDBACK_ENABLED
  API_IMAGE API_IMAGE_TAG API_IMAGE_REF API_JAVA_MAX_RAM_PERCENTAGE
  DB_HOST DB_PORT DB_NAME DB_USER DB_PASSWORD TEMPORAL_TARGET_HOST
  APP_INTERNAL_WORKER_PROGRESS_TOKEN APP_MONITORING_PROMETHEUS_BASE_URL
  APP_MONITORING_PROMETHEUS_TIMEOUT_MILLIS APP_MONITORING_LOKI_BASE_URL
  APP_MONITORING_LOKI_TIMEOUT_MILLIS APP_MONITORING_GRAFANA_BASE_URL
  APP_MONITORING_LOG_ALERT_ENABLED APP_MONITORING_LOG_ALERT_INTERVAL_MS
  APP_MONITORING_LOG_ALERT_COOLDOWN_MINUTES APP_ADMIN_SWAGGER_ENABLED
  APP_CORS_ALLOWED_ORIGINS APP_JWT_SECRET APP_JWT_ISSUER APP_JWT_AUDIENCE
  APP_JWT_CLOCK_SKEW_SECONDS APP_REFRESH_TOKEN_PEPPER APP_COOKIE_SIGNING_SECRET
  APP_SECURITY_REFRESH_ORIGIN_CHECK_ENABLED APP_SECURITY_REFRESH_ORIGIN_CHECK_ALLOW_MISSING
  APP_COOKIE_SAME_SITE APP_COOKIE_SECURE GOOGLE_LOGIN_CLIENT_ID
  GOOGLE_LOGIN_CLIENT_SECRET OAUTH_REDIRECT_URIS APP_OAUTH_ACCESS_TOKEN_QUERY_ENABLED
  SLACK_WEBHOOK_URL BILLING_SLACK_WEBHOOK_URL SUPABASE_URL SUPABASE_SERVICE_ROLE_KEY SUPABASE_BUCKET_NAME
  SUPABASE_SIGNED_URL_TTL_SECONDS
  BILLING_PURCHASE_ENABLED BILLING_PAYMENT_ADAPTER
  APP_BILLING_RENEWAL_RECONCILIATION_ENABLED APP_BILLING_RENEWAL_RECONCILIATION_TARGET_ORDER_ID APP_BILLING_RENEWAL_RECONCILIATION_MAX_ATTEMPTS
  APP_TEMPORAL_REFERENCE_IDEATION_ENABLED
  APP_TEMPORAL_PERSISTENCE_MAX_CONCURRENT_ACTIVITIES
  APP_RATE_LIMIT_CAPACITY APP_RATE_LIMIT_REFILL_TOKENS_PER_SECOND
  SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE
  APP_TOSS_CLIENT_KEY APP_TOSS_SECRET_KEY APP_BILLING_RETURN_BASE_URL
  APP_BILLING_KEY_ENCRYPTION_KEY APP_BILLING_KEY_ENCRYPTION_KEY_VERSION
  PROJECT_RETENTION_REQUIRE_GENERATION_PLATFORM PROJECT_RETENTION_ENFORCEMENT_ENABLED
  PROJECT_RETENTION_PURGE_ENABLED APP_ACCOUNT_IDENTITY_PEPPER
  APP_ACCOUNT_WITHDRAWAL_ENABLED APP_ACCOUNT_WITHDRAWAL_CANARY_USER_IDS
  API_DEPLOY_MIN_AVAILABLE_MB API_DOCKER_MEMORY_LIMIT
  API_DOCKER_MEMORY_RESERVATION API_DOCKER_MEMORY_SWAP API_DOCKER_LOG_MAX_SIZE
  API_DOCKER_LOG_MAX_FILE
)

if [[ "$LOCAL_RUNNER_MODE" == false ]]; then
  API_IMAGE_REF="${API_IMAGE:-}:${API_IMAGE_TAG:-}"
fi

for variable_name in "${required_variables[@]}"; do
  if [[ -z "${!variable_name+x}" ]]; then
    echo "Missing required SSM parameter input: ${variable_name}" >&2
    exit 1
  fi
  variable_value=${!variable_name}
  if [[ "$variable_value" == *$'\n'* || "$variable_value" == *$'\r'* ]]; then
    echo "SSM parameter input must be single-line: ${variable_name}" >&2
    exit 1
  fi
  export "BUKAE_SSM_${variable_name}=${variable_value}"
done

for variable_name in APP_RATE_LIMIT_CAPACITY APP_RATE_LIMIT_REFILL_TOKENS_PER_SECOND; do
  variable_value=${!variable_name}
  if [[ ! "$variable_value" =~ ^[1-9][0-9]{0,4}$ ]] || (( variable_value > 10000 )); then
    echo "${variable_name} must be an integer between 1 and 10000" >&2
    exit 1
  fi
done

if [[ ! "$SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE" =~ ^[1-9][0-9]?$ ]] || (( SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE > 80 )); then
  echo 'SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE must be an integer between 1 and 80' >&2
  exit 1
fi

case "$APP_TEMPORAL_REFERENCE_IDEATION_ENABLED" in
  true|false) ;;
  *) echo 'APP_TEMPORAL_REFERENCE_IDEATION_ENABLED must be exactly true or false' >&2; exit 1 ;;
esac

if [[ ! "$APP_TEMPORAL_PERSISTENCE_MAX_CONCURRENT_ACTIVITIES" =~ ^[1-9][0-9]{0,2}$ ]] || (( APP_TEMPORAL_PERSISTENCE_MAX_CONCURRENT_ACTIVITIES > 200 )); then
  echo 'APP_TEMPORAL_PERSISTENCE_MAX_CONCURRENT_ACTIVITIES must be an integer between 1 and 200' >&2
  exit 1
fi

# Encode only after single-line validation. Values stay data even when a JWK
# contains shell quotes, substitutions or template-like text. Never log payload.
mcp_runtime_env_base64=$(jq -nr '
  ["MCP_ENABLED", "MCP_AUTH_ENABLED", "MCP_ALLOWED_HOSTS", "MCP_AUTH_ISSUER", "MCP_AUTH_RESOURCE",
   "MCP_AUTH_SIGNING_KEY_JWK", "MCP_AUTH_ENCRYPTION_KEY", "MCP_AUTH_PREVIOUS_PUBLIC_JWKS",
   "MCP_DCR_ENABLED", "MCP_DCR_MAX_BODY_BYTES", "MCP_DCR_PER_IP_PER_MINUTE",
   "MCP_DCR_GLOBAL_PER_MINUTE", "MCP_DCR_MAX_CLIENTS", "MCP_IDEATION_READ_ENABLED", "MCP_REFERENCE_CREATE_ENABLED"]
  | map(. as $name | $name + "=" + env["BUKAE_SSM_" + $name])
  | join("\n") + "\n" | @base64
')

commands_template=$(cat <<'COMMANDS'
set -e
exec 9>/var/lock/bukae-deploy.lock
if ! flock -w 30 9; then echo 'Backend deployment lock acquisition failed'; exit 1; fi
echo 'Backend deployment lock acquired'
SMOKE_SOURCE_SHA256='__SMOKE_SOURCE_SHA256__'
AUTH_STATE_ENABLED='__APP_AUTH_STATE_ENABLED__'
FEEDBACK_ENABLED='__APP_FEEDBACK_ENABLED__'
AUTH_STATE_SOURCE_SHA256='__AUTH_STATE_SOURCE_SHA256__'
SMOKE_PATH=/usr/local/lib/bukae/monitoring/smoke-check.sh
API_RUNTIME_ENV_DIR=/etc/bukae-api-server
API_RUNTIME_ENV_PATH=${API_RUNTIME_ENV_DIR}/runtime.env
API_RUNTIME_ENV_TMP=
REFERENCE_READINESS_BODY_FILE=
SMOKE_SYNC_PASS='SMOKE_CHECK_SOURCE_SYNC=PASS'
SMOKE_SYNC_FAIL='SMOKE_CHECK_SOURCE_SYNC=FAIL reason=PROVENANCE'
fail_smoke_source_sync() {
  printf '%s\n' "$SMOKE_SYNC_FAIL"
  exit 1
}
cleanup_smoke_source_sync() {
  DEPLOY_EXIT_STATUS=$?
  if [ "$DEPLOY_EXIT_STATUS" -ne 0 ]; then
    DEPLOY_PRESERVE_EVIDENCE=1
  fi
  if [ -n "$SMOKE_TMP" ]; then
    sudo rm -f "$SMOKE_TMP" >/dev/null 2>&1 || true
  fi
  if [ -n "$REFERENCE_READINESS_BODY_FILE" ]; then
    rm -f "$REFERENCE_READINESS_BODY_FILE" >/dev/null 2>&1 || true
  fi
  if [ -n "$API_RUNTIME_ENV_TMP" ]; then
    sudo rm -f "$API_RUNTIME_ENV_TMP" >/dev/null 2>&1 || true
  fi
  sudo rm -f /tmp/bukae-api.env >/dev/null 2>&1 || true
  if [ "${DEPLOY_PRESERVE_EVIDENCE:-0}" = "0" ] && [ -n "${DEPLOY_EVIDENCE_DIR:-}" ]; then
    sudo rm -rf "$DEPLOY_EVIDENCE_DIR" >/dev/null 2>&1 || true
  fi
  flock -u 9 || true
  exec 9>&- || true
}
trap cleanup_smoke_source_sync EXIT
OLD_IMAGE=$(sudo docker inspect --format='{{.Config.Image}}' bukae-api-server 2>/dev/null || true)
OLD_QUARANTINE_NAME="bukae-api-server-previous-__API_IMAGE_TAG__"
DEPLOY_EVIDENCE_DIR=$(sudo mktemp -d /tmp/bukae-api-deploy.XXXXXX)
sudo chmod 700 "$DEPLOY_EVIDENCE_DIR"
DEPLOY_PRESERVE_EVIDENCE=0
OLD_QUARANTINED=0
echo 'API deploy preflight: current memory/container snapshot'
free -h
sudo docker stats --no-stream bukae-api-server || true
sudo docker inspect --format='Memory={{.HostConfig.Memory}} MemorySwap={{.HostConfig.MemorySwap}} OOMKilled={{.State.OOMKilled}} Health={{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}} Image={{.Config.Image}}' bukae-api-server || true
if [ -n "$OLD_IMAGE" ]; then
  sudo docker inspect bukae-api-server > "$DEPLOY_EVIDENCE_DIR/old.inspect.json"
  sudo docker inspect --format='{{range .Config.Env}}{{println .}}{{end}}' bukae-api-server > "$DEPLOY_EVIDENCE_DIR/old.env"
  sudo docker logs --timestamps --tail 500 bukae-api-server > "$DEPLOY_EVIDENCE_DIR/old.log" 2>&1 || true
  sudo chmod 600 "$DEPLOY_EVIDENCE_DIR/old.inspect.json" "$DEPLOY_EVIDENCE_DIR/old.env" "$DEPLOY_EVIDENCE_DIR/old.log"
  if sudo docker inspect "$OLD_QUARANTINE_NAME" >/dev/null 2>&1; then
    echo "API_DEPLOY_QUARANTINE_BLOCKED reason=NAME_IN_USE name=$OLD_QUARANTINE_NAME"
    DEPLOY_PRESERVE_EVIDENCE=1
    exit 1
  fi
fi
rollback_api_deploy() {
  printf '%s\n' 'API_DEPLOY_ROLLBACK_ATTEMPTED'
  sudo docker rm -f bukae-api-server >/dev/null 2>&1 || true
  REMOVAL_INSPECT_STATUS=0
  REMOVAL_INSPECT_OUTPUT=$(sudo docker inspect bukae-api-server 2>&1) || REMOVAL_INSPECT_STATUS=$?
  if [ "$REMOVAL_INSPECT_STATUS" -eq 0 ]; then
    printf '%s\n' 'API_DEPLOY_ROLLBACK_FAILED reason=FAILED_CONTAINER_REMOVE'
    return 1
  fi
  if ! printf '%s' "$REMOVAL_INSPECT_OUTPUT" | grep -Eqi 'no such object|no such container'; then
    printf '%s\n' 'API_DEPLOY_ROLLBACK_FAILED reason=FAILED_CONTAINER_REMOVE'
    return 1
  fi
  if [ -z "$OLD_IMAGE" ] || [ "$OLD_QUARANTINED" != "1" ]; then
    printf '%s\n' 'API_DEPLOY_FIRST_DEPLOY_NO_PREVIOUS_IMAGE'
    return 1
  fi
  if ! sudo docker rename "$OLD_QUARANTINE_NAME" bukae-api-server; then
    printf '%s\n' 'API_DEPLOY_ROLLBACK_FAILED reason=RESTORE_START'
    return 1
  fi
  OLD_QUARANTINED=0
  if ! sudo docker start bukae-api-server >/dev/null; then
    printf '%s\n' 'API_DEPLOY_ROLLBACK_FAILED reason=RESTORE_START'
    return 1
  fi
  RESTORED_API_IMAGE=$(sudo docker inspect --format='{{.Config.Image}}' bukae-api-server 2>/dev/null || true)
  if [ "$RESTORED_API_IMAGE" != "$OLD_IMAGE" ]; then
    printf '%s\n' 'API_DEPLOY_ROLLBACK_FAILED reason=RESTORED_IMAGE_MISMATCH'
    return 1
  fi
  ROLLBACK_HEALTH=0
  for ROLLBACK_HEALTH_ATTEMPT in $(seq 1 40); do
    ROLLBACK_HEALTH_BODY=$(sudo docker inspect --format='{{if .State.Health}}{{.State.Health.Status}}{{else}}no-healthcheck{{end}}' bukae-api-server 2>/dev/null || true)
    if [ "$ROLLBACK_HEALTH_BODY" = "healthy" ]; then
      ROLLBACK_HEALTH=1
      break
    fi
    if [ "$ROLLBACK_HEALTH_ATTEMPT" -lt 40 ]; then sleep 3; fi
  done
  if [ "$ROLLBACK_HEALTH" != "1" ]; then
    printf '%s\n' 'API_DEPLOY_ROLLBACK_FAILED reason=RESTORED_HEALTH'
    return 1
  fi
  ROLLBACK_LIVENESS=0
  for ROLLBACK_ATTEMPT in $(seq 1 40); do
    ROLLBACK_LIVENESS_BODY=$(timeout 5s sudo docker exec bukae-api-server wget -qO- http://127.0.0.1:8080/actuator/health/liveness 2>/dev/null || true)
    if printf '%s' "$ROLLBACK_LIVENESS_BODY" | grep -q '"status":"UP"'; then
      ROLLBACK_LIVENESS=1
      break
    fi
    if [ "$ROLLBACK_ATTEMPT" -lt 40 ]; then sleep 3; fi
  done
  if [ "$ROLLBACK_LIVENESS" != "1" ]; then
    printf '%s\n' 'API_DEPLOY_ROLLBACK_FAILED reason=RESTORED_LIVENESS'
    return 1
  fi
  printf '%s\n' 'API_DEPLOY_ROLLBACK_RESTORED'
  return 0
}
fail_api_deploy() {
  printf 'API_DEPLOY_FAILED reason=%s\n' "$1"
  DEPLOY_PRESERVE_EVIDENCE=1
  sudo docker inspect bukae-api-server > "$DEPLOY_EVIDENCE_DIR/candidate.inspect.json" 2>/dev/null || true
  sudo docker logs --timestamps --tail 500 bukae-api-server > "$DEPLOY_EVIDENCE_DIR/candidate.log" 2>&1 || true
  sudo chmod 600 "$DEPLOY_EVIDENCE_DIR/candidate.inspect.json" "$DEPLOY_EVIDENCE_DIR/candidate.log" 2>/dev/null || true
  rollback_api_deploy || true
  printf 'API_DEPLOY_EVIDENCE_DIR=%s\n' "$DEPLOY_EVIDENCE_DIR"
  exit 1
}
sudo docker pull __API_IMAGE_REF__
sudo install -d -o root -g root -m 0750 "$API_RUNTIME_ENV_DIR"
API_RUNTIME_ENV_TMP=$(sudo mktemp "$API_RUNTIME_ENV_DIR/.runtime.env.XXXXXX")
sudo chown root:root "$API_RUNTIME_ENV_TMP"
sudo chmod 600 "$API_RUNTIME_ENV_TMP"
sudo ln -sfn "$API_RUNTIME_ENV_TMP" /tmp/bukae-api.env
printf '%s\n' 'TZ=Asia/Seoul' 'SPRING_PROFILES_ACTIVE=prod' 'SERVER_ADDRESS=127.0.0.1' 'JAVA_MAX_RAM_PERCENTAGE=__API_JAVA_MAX_RAM_PERCENTAGE__' 'POSTGRES_HOST=__DB_HOST__' 'POSTGRES_PORT=__DB_PORT__' 'POSTGRES_DB=__DB_NAME__' 'POSTGRES_USER=__DB_USER__' 'POSTGRES_PASSWORD=__DB_PASSWORD__' 'SPRING_JPA_HIBERNATE_DDL_AUTO=validate' 'APP_TEMPORAL_ENABLED=true' 'APP_TEMPORAL_TARGET=__TEMPORAL_TARGET_HOST__' 'APP_TEMPORAL_NAMESPACE=default' 'APP_TEMPORAL_PROJECT_WORKFLOW_ID_PREFIX=project' 'APP_INTERNAL_WORKER_PROGRESS_TOKEN=__APP_INTERNAL_WORKER_PROGRESS_TOKEN__' 'APP_MONITORING_PROMETHEUS_BASE_URL=__APP_MONITORING_PROMETHEUS_BASE_URL__' 'APP_MONITORING_PROMETHEUS_TIMEOUT_MILLIS=__APP_MONITORING_PROMETHEUS_TIMEOUT_MILLIS__' 'APP_MONITORING_LOKI_BASE_URL=__APP_MONITORING_LOKI_BASE_URL__' 'APP_MONITORING_LOKI_TIMEOUT_MILLIS=__APP_MONITORING_LOKI_TIMEOUT_MILLIS__' 'APP_MONITORING_GRAFANA_BASE_URL=__APP_MONITORING_GRAFANA_BASE_URL__' 'APP_MONITORING_LOG_ALERT_ENABLED=__APP_MONITORING_LOG_ALERT_ENABLED__' 'APP_MONITORING_LOG_ALERT_INTERVAL_MS=__APP_MONITORING_LOG_ALERT_INTERVAL_MS__' 'APP_MONITORING_LOG_ALERT_COOLDOWN_MINUTES=__APP_MONITORING_LOG_ALERT_COOLDOWN_MINUTES__' 'APP_ADMIN_SWAGGER_ENABLED=__APP_ADMIN_SWAGGER_ENABLED__' 'APP_CORS_ALLOWED_ORIGINS=__APP_CORS_ALLOWED_ORIGINS__' 'APP_JWT_SECRET=__APP_JWT_SECRET__' 'APP_JWT_ISSUER=__APP_JWT_ISSUER__' 'APP_JWT_AUDIENCE=__APP_JWT_AUDIENCE__' 'APP_JWT_CLOCK_SKEW_SECONDS=__APP_JWT_CLOCK_SKEW_SECONDS__' 'APP_REFRESH_TOKEN_PEPPER=__APP_REFRESH_TOKEN_PEPPER__' 'APP_COOKIE_SIGNING_SECRET=__APP_COOKIE_SIGNING_SECRET__' 'APP_SECURITY_REFRESH_ORIGIN_CHECK_ENABLED=__APP_SECURITY_REFRESH_ORIGIN_CHECK_ENABLED__' 'APP_SECURITY_REFRESH_ORIGIN_CHECK_ALLOW_MISSING=__APP_SECURITY_REFRESH_ORIGIN_CHECK_ALLOW_MISSING__' 'APP_JWT_ACCESS_TOKEN_EXPIRATION_MS=3600000' 'APP_JWT_REFRESH_TOKEN_EXPIRATION_MS=604800000' 'APP_COOKIE_SAME_SITE=__APP_COOKIE_SAME_SITE__' 'APP_COOKIE_SECURE=__APP_COOKIE_SECURE__' 'GOOGLE_LOGIN_CLIENT_ID=__GOOGLE_LOGIN_CLIENT_ID__' 'GOOGLE_LOGIN_CLIENT_SECRET=__GOOGLE_LOGIN_CLIENT_SECRET__' 'OAUTH_REDIRECT_URIS=__OAUTH_REDIRECT_URIS__' 'APP_OAUTH_ACCESS_TOKEN_QUERY_ENABLED=__APP_OAUTH_ACCESS_TOKEN_QUERY_ENABLED__' 'SLACK_WEBHOOK_URL=__SLACK_WEBHOOK_URL__' 'BILLING_SLACK_WEBHOOK_URL=__BILLING_SLACK_WEBHOOK_URL__' 'SUPABASE_URL=__SUPABASE_URL__' 'SUPABASE_SERVICE_ROLE_KEY=__SUPABASE_SERVICE_ROLE_KEY__' 'SUPABASE_BUCKET_NAME=__SUPABASE_BUCKET_NAME__' 'SUPABASE_SIGNED_URL_TTL_SECONDS=__SUPABASE_SIGNED_URL_TTL_SECONDS__' 'BILLING_PURCHASE_ENABLED=__BILLING_PURCHASE_ENABLED__' 'BILLING_PAYMENT_ADAPTER=__BILLING_PAYMENT_ADAPTER__' 'APP_TOSS_CLIENT_KEY=__APP_TOSS_CLIENT_KEY__' 'APP_TOSS_SECRET_KEY=__APP_TOSS_SECRET_KEY__' 'APP_BILLING_RETURN_BASE_URL=__APP_BILLING_RETURN_BASE_URL__' 'APP_BILLING_KEY_ENCRYPTION_KEY=__APP_BILLING_KEY_ENCRYPTION_KEY__' 'APP_BILLING_KEY_ENCRYPTION_KEY_VERSION=__APP_BILLING_KEY_ENCRYPTION_KEY_VERSION__' | sudo tee /tmp/bukae-api.env >/dev/null
printf '%s\n' 'APP_BILLING_RENEWAL_RECONCILIATION_ENABLED=__APP_BILLING_RENEWAL_RECONCILIATION_ENABLED__' 'APP_BILLING_RENEWAL_RECONCILIATION_TARGET_ORDER_ID=__APP_BILLING_RENEWAL_RECONCILIATION_TARGET_ORDER_ID__' 'APP_BILLING_RENEWAL_RECONCILIATION_MAX_ATTEMPTS=__APP_BILLING_RENEWAL_RECONCILIATION_MAX_ATTEMPTS__' | sudo tee -a /tmp/bukae-api.env >/dev/null
printf '%s\n' 'APP_TEMPORAL_REFERENCE_IDEATION_ENABLED=__APP_TEMPORAL_REFERENCE_IDEATION_ENABLED__' | sudo tee -a /tmp/bukae-api.env >/dev/null
printf '%s' '__MCP_RUNTIME_ENV_BASE64__' | base64 --decode | sudo tee -a /tmp/bukae-api.env >/dev/null
printf '%s\n' 'APP_RATE_LIMIT_CAPACITY=__APP_RATE_LIMIT_CAPACITY__' 'APP_RATE_LIMIT_REFILL_TOKENS_PER_SECOND=__APP_RATE_LIMIT_REFILL_TOKENS_PER_SECOND__' | sudo tee -a /tmp/bukae-api.env >/dev/null
printf '%s\n' 'SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE=__SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE__' | sudo tee -a /tmp/bukae-api.env >/dev/null
printf '%s\n' 'APP_AUTH_STATE_ENABLED=__APP_AUTH_STATE_ENABLED__' 'APP_AUTH_STATE_REDIS_HOST=127.0.0.1' 'APP_AUTH_STATE_REDIS_PORT=6379' 'APP_AUTH_STATE_REDIS_USERNAME=bukae_auth' 'APP_AUTH_STATE_REDIS_COMMAND_TIMEOUT=500ms' 'APP_AUTH_STATE_MAX_CONCURRENT_LOADS=4' | sudo tee -a /tmp/bukae-api.env >/dev/null
printf '%s\n' 'APP_FEEDBACK_ENABLED=__APP_FEEDBACK_ENABLED__' | sudo tee -a /tmp/bukae-api.env >/dev/null
printf '%s\n' 'APP_TEMPORAL_PERSISTENCE_MAX_CONCURRENT_ACTIVITIES=__APP_TEMPORAL_PERSISTENCE_MAX_CONCURRENT_ACTIVITIES__' | sudo tee -a /tmp/bukae-api.env >/dev/null
for KEY in APP_BILLING_RENEWAL_RECONCILIATION_ENABLED; do sudo grep -Eq "^${KEY}=(true|false)$" /tmp/bukae-api.env || { echo "Invalid recovery boolean: ${KEY}"; exit 1; }; done
if ! sudo grep -qx 'APP_TEMPORAL_REFERENCE_IDEATION_ENABLED=__APP_TEMPORAL_REFERENCE_IDEATION_ENABLED__' /tmp/bukae-api.env; then echo 'Reference ideation gate render failed'; exit 1; fi
for KEY in APP_BILLING_RENEWAL_RECONCILIATION_MAX_ATTEMPTS; do sudo grep -Eq "^${KEY}=[1-9][0-9]*$" /tmp/bukae-api.env || { echo "Invalid recovery max attempts: ${KEY}"; exit 1; }; done
RENEWAL_RECOVERY_ENABLED=$(sudo sed -n 's/^APP_BILLING_RENEWAL_RECONCILIATION_ENABLED=//p' /tmp/bukae-api.env)
RENEWAL_RECOVERY_ORDER=$(sudo sed -n 's/^APP_BILLING_RENEWAL_RECONCILIATION_TARGET_ORDER_ID=//p' /tmp/bukae-api.env)
if [ "$RENEWAL_RECOVERY_ENABLED" = true ] && ! printf '%s' "$RENEWAL_RECOVERY_ORDER" | grep -Eq '^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$'; then echo 'Enabled renewal recovery requires one safe exact order id'; exit 1; fi
if [ "$RENEWAL_RECOVERY_ENABLED" = false ] && [ -n "$RENEWAL_RECOVERY_ORDER" ]; then echo 'Disabled renewal recovery must not carry a target order id'; exit 1; fi
echo 'Recovery deployment configuration rendered (values redacted)'
REQUIRED_API_VARS='BILLING_PURCHASE_ENABLED BILLING_PAYMENT_ADAPTER'; for KEY in $REQUIRED_API_VARS; do if ! sudo grep -Eq "^${KEY}=.+$" /tmp/bukae-api.env; then echo "Missing or blank required API variable: ${KEY}"; exit 1; fi; done; echo 'Required API variable preflight passed'
if ! sudo grep -qx "SPRING_JPA_HIBERNATE_DDL_AUTO=validate" /tmp/bukae-api.env; then echo 'DDL auto must be exactly validate'; exit 1; fi
printf '%s\n' 'PROJECT_RETENTION_REQUIRE_GENERATION_PLATFORM=__PROJECT_RETENTION_REQUIRE_GENERATION_PLATFORM__' 'PROJECT_RETENTION_ENFORCEMENT_ENABLED=__PROJECT_RETENTION_ENFORCEMENT_ENABLED__' 'PROJECT_RETENTION_PURGE_ENABLED=__PROJECT_RETENTION_PURGE_ENABLED__' | sudo tee -a /tmp/bukae-api.env >/dev/null
printf '%s\n' 'APP_TEMPORAL_DISPATCH_ENABLED=true' 'APP_TEMPORAL_REFERENCE_V2_ENABLED=true' | sudo tee -a /tmp/bukae-api.env >/dev/null
if ! sudo grep -qx 'APP_TEMPORAL_TARGET=127.0.0.1:7233' /tmp/bukae-api.env; then echo 'APP_TEMPORAL_TARGET contract mismatch (redacted)'; exit 1; fi
sudo chmod 600 /tmp/bukae-api.env "$DEPLOY_EVIDENCE_DIR/old.env" 2>/dev/null || true
printf '%s\n' 'APP_ACCOUNT_IDENTITY_PEPPER=__APP_ACCOUNT_IDENTITY_PEPPER__' 'APP_ACCOUNT_WITHDRAWAL_ENABLED=__APP_ACCOUNT_WITHDRAWAL_ENABLED__' 'APP_ACCOUNT_WITHDRAWAL_CANARY_USER_IDS=__APP_ACCOUNT_WITHDRAWAL_CANARY_USER_IDS__' | sudo tee -a /tmp/bukae-api.env >/dev/null; if ! sudo grep -Eq "^APP_ACCOUNT_IDENTITY_PEPPER=.+$" /tmp/bukae-api.env; then echo 'Missing or blank required API variable: APP_ACCOUNT_IDENTITY_PEPPER'; exit 1; fi
REQUIRED_TOSS_VARS='APP_TOSS_CLIENT_KEY APP_TOSS_SECRET_KEY APP_BILLING_RETURN_BASE_URL APP_BILLING_KEY_ENCRYPTION_KEY APP_BILLING_KEY_ENCRYPTION_KEY_VERSION'; for KEY in $REQUIRED_TOSS_VARS; do if ! sudo grep -Eq "^${KEY}=.+$" /tmp/bukae-api.env; then echo "Missing or blank required Toss variable: ${KEY}"; exit 1; fi; done; RETURN_BASE_URL=$(sudo sed -n 's/^APP_BILLING_RETURN_BASE_URL=//p' /tmp/bukae-api.env); if ! printf '%s' "${RETURN_BASE_URL}" | grep -Eq '^https://[^/?[:space:]]+([/?][^[:space:]]*)?$'; then echo 'APP_BILLING_RETURN_BASE_URL must be HTTPS with a host'; exit 1; fi; ENCRYPTION_KEY=$(sudo sed -n 's/^APP_BILLING_KEY_ENCRYPTION_KEY=//p' /tmp/bukae-api.env); KEY_FILE=/tmp/bukae-billing-key.bin; rm -f "${KEY_FILE}"; if ! printf '%s' "${ENCRYPTION_KEY}" | base64 --decode > "${KEY_FILE}" 2>/dev/null; then rm -f "${KEY_FILE}"; echo 'APP_BILLING_KEY_ENCRYPTION_KEY must be valid Base64'; exit 1; fi; DECODED_BYTES=$(wc -c < "${KEY_FILE}"); rm -f "${KEY_FILE}"; if [ "${DECODED_BYTES}" -ne 32 ]; then echo 'APP_BILLING_KEY_ENCRYPTION_KEY must decode to exactly 32 bytes'; exit 1; fi; KEY_VERSION=$(sudo sed -n 's/^APP_BILLING_KEY_ENCRYPTION_KEY_VERSION=//p' /tmp/bukae-api.env); if ! printf '%s' "${KEY_VERSION}" | grep -Eq '^[1-9][0-9]*$'; then echo 'APP_BILLING_KEY_ENCRYPTION_KEY_VERSION must be positive'; exit 1; fi; echo 'Toss configuration preflight passed (values redacted)'
API_DEPLOY_MIN_AVAILABLE_MB=__API_DEPLOY_MIN_AVAILABLE_MB__; AVAILABLE_MB=$(awk '/MemAvailable:/ {print int($2/1024)}' /proc/meminfo); echo API deploy memory preflight: available=${AVAILABLE_MB}MiB required=${API_DEPLOY_MIN_AVAILABLE_MB}MiB; if [ ${AVAILABLE_MB} -lt ${API_DEPLOY_MIN_AVAILABLE_MB} ]; then echo 'Not enough available memory before API replacement'; exit 1; fi
TEMPORAL_READINESS_PATH=/usr/local/sbin/bukae-temporal-only-readiness; TEMPORAL_PRECHECK_ATTEMPTS=8; TEMPORAL_PRECHECK_PASS=0; TEMPORAL_PRECHECK_REASON=; for TEMPORAL_PRECHECK_ATTEMPT in $(seq 1 "${TEMPORAL_PRECHECK_ATTEMPTS}"); do if [ -x "${TEMPORAL_READINESS_PATH}" ]; then TEMPORAL_PRECHECK_RESULT=$(sudo env AI_IMAGE_REFERENCE=diagnostic/disabled@sha256:0000000000000000000000000000000000000000000000000000000000000000 timeout 15s "${TEMPORAL_READINESS_PATH}" 2>&1 || true); TEMPORAL_PRECHECK_REASON_CANDIDATE=$(printf '%s\n' "${TEMPORAL_PRECHECK_RESULT}" | sed -nE 's/^TEMPORAL_ONLY_READINESS=BLOCKED:([a-z0-9_]+) *$/\1/p; s/^TEMPORAL_READINESS=BLOCKED:([a-z0-9_]+) *$/\1/p' | head -n 1); if [ -n "${TEMPORAL_PRECHECK_REASON_CANDIDATE}" ]; then TEMPORAL_PRECHECK_REASON=${TEMPORAL_PRECHECK_REASON_CANDIDATE}; fi; if printf '%s\n' "${TEMPORAL_PRECHECK_RESULT}" | grep -Eq '^TEMPORAL_ONLY_READINESS=PASS *$|^TEMPORAL_READINESS=PASS *$'; then TEMPORAL_PRECHECK_PASS=1; break; fi; fi; if [ "${TEMPORAL_PRECHECK_ATTEMPT}" -lt "${TEMPORAL_PRECHECK_ATTEMPTS}" ]; then sleep 2; fi; done; if [ "${TEMPORAL_PRECHECK_PASS}" != "1" ]; then if [ -n "${TEMPORAL_PRECHECK_REASON}" ]; then printf 'TEMPORAL_PRECHECK=BLOCKED reason=%s\n' "${TEMPORAL_PRECHECK_REASON}"; else echo 'TEMPORAL_PRECHECK=BLOCKED'; fi; exit 1; fi; echo 'TEMPORAL_PRECHECK=PASS'
if [ "$AUTH_STATE_ENABLED" = true ]; then
  AUTH_STATE_PATH=/usr/local/lib/bukae/auth-state/deploy.py
  [ "$(sudo /usr/bin/stat -c '%u:%g:%a' "$AUTH_STATE_PATH")" = '0:0:750' ] || { echo 'AUTH_STATE_DEPLOY=BLOCKED reason=HELPER_PROVENANCE'; exit 1; }
  [ "$(sudo /usr/bin/sha256sum "$AUTH_STATE_PATH" | awk '{print $1}')" = "$AUTH_STATE_SOURCE_SHA256" ] || { echo 'AUTH_STATE_DEPLOY=BLOCKED reason=HELPER_DIGEST'; exit 1; }
  # The root helper provisions credentials locally; never serialize the password in CI commands.
  sudo python3 /usr/local/lib/bukae/auth-state/deploy.py prepare
fi
if [ "$FEEDBACK_ENABLED" = true ]; then
  # Prepare the feedback ACL and runtime secret before stopping the old API. Queue keys survive redeploys.
  sudo python3 /usr/local/lib/bukae/auth-state/deploy.py feedback_prepare
fi
if [ -n "$OLD_IMAGE" ]; then
  sudo docker stop bukae-api-server || true
  if [ "$AUTH_STATE_ENABLED" = true ] && [ "$(sudo docker inspect --format='{{.State.Running}}' bukae-api-server)" != false ]; then
    echo 'AUTH_STATE_DEPLOY=BLOCKED reason=PREVIOUS_API_RUNNING'
    exit 1
  fi
  sudo docker rename bukae-api-server "$OLD_QUARANTINE_NAME"
  OLD_QUARANTINED=1
  printf 'API_DEPLOY_PREVIOUS_QUARANTINED name=%s image=%s\n' "$OLD_QUARANTINE_NAME" "$OLD_IMAGE"
fi
if [ "$AUTH_STATE_ENABLED" = true ]; then
  # Old admission must stop before invalidating projections across a cache-mode cutover.
  if ! sudo python3 /usr/local/lib/bukae/auth-state/deploy.py invalidate; then fail_api_deploy auth_state_invalidate; fi
fi
sudo mv -f "$API_RUNTIME_ENV_TMP" "$API_RUNTIME_ENV_PATH"
API_RUNTIME_ENV_TMP=
sudo rm -f /tmp/bukae-api.env
if ! sudo docker run -d --name bukae-api-server --network host --restart always --memory=__API_DOCKER_MEMORY_LIMIT__ --memory-reservation=__API_DOCKER_MEMORY_RESERVATION__ --memory-swap=__API_DOCKER_MEMORY_SWAP__ --log-driver json-file --log-opt max-size=__API_DOCKER_LOG_MAX_SIZE__ --log-opt max-file=__API_DOCKER_LOG_MAX_FILE__ --env-file "$API_RUNTIME_ENV_PATH" __API_IMAGE_REF__; then echo 'API container start command failed'; sudo docker inspect --format='OOMKilled={{.State.OOMKilled}} ExitCode={{.State.ExitCode}} Error={{.State.Error}}' bukae-api-server 2>/dev/null || true; fail_api_deploy start_command; fi
if ! sudo docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' bukae-api-server | grep -qx 'APP_TEMPORAL_REFERENCE_IDEATION_ENABLED=__APP_TEMPORAL_REFERENCE_IDEATION_ENABLED__'; then echo 'Reference ideation gate effective env verification failed'; fail_api_deploy reference_ideation_gate; fi
if ! sudo docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' bukae-api-server | grep -qx 'APP_FEEDBACK_ENABLED=__APP_FEEDBACK_ENABLED__'; then echo 'Feedback gate effective env verification failed'; fail_api_deploy feedback_gate; fi
for RATE_LIMIT_ENV in 'APP_RATE_LIMIT_CAPACITY=__APP_RATE_LIMIT_CAPACITY__' 'APP_RATE_LIMIT_REFILL_TOKENS_PER_SECOND=__APP_RATE_LIMIT_REFILL_TOKENS_PER_SECOND__'; do
  if ! sudo docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' bukae-api-server | grep -qx "$RATE_LIMIT_ENV"; then
    echo 'Rate limit effective env verification failed'
    fail_api_deploy rate_limit_env
  fi
  printf 'API_RATE_LIMIT_EFFECTIVE %s\n' "$RATE_LIMIT_ENV"
done
if ! sudo docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' bukae-api-server | grep -qx 'SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE=__SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE__'; then
  echo 'Hikari maximum pool size effective env verification failed'
  fail_api_deploy hikari_pool_env
fi
echo 'API_HIKARI_MAXIMUM_POOL_SIZE_EFFECTIVE=__SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE__'
HEALTHY=0; for i in $(seq 1 40); do DOCKER_HEALTH=$(sudo docker inspect --format='{{if .State.Health}}{{.State.Health.Status}}{{else}}no-healthcheck{{end}}' bukae-api-server 2>/dev/null || true); if [ "$DOCKER_HEALTH" = "healthy" ]; then HEALTHY=1; echo "API health check passed: docker=$DOCKER_HEALTH"; break; fi; echo "Waiting for API health: attempt=$i docker=${DOCKER_HEALTH:-unknown}"; sleep 3; done; if [ "$HEALTHY" != "1" ]; then echo 'API health check failed'; sudo docker logs --tail 300 bukae-api-server || true; sudo docker inspect --format='OOMKilled={{.State.OOMKilled}} ExitCode={{.State.ExitCode}} Error={{.State.Error}}' bukae-api-server || true; dmesg -T 2>/dev/null | tail -100 | grep -Ei 'oom|out of memory|killed process' || true; fi
if [ "$HEALTHY" != "1" ]; then fail_api_deploy docker_health; fi
API_LIVENESS=$(timeout 5s sudo docker exec bukae-api-server wget -qO- http://127.0.0.1:8080/actuator/health/liveness 2>/dev/null || true); if printf '%s' "$API_LIVENESS" | grep -q '"status":"UP"'; then echo 'API_LIVENESS=PASS'; else echo 'API_LIVENESS=BLOCKED'; fail_api_deploy api_liveness; fi
if [ "$AUTH_STATE_ENABLED" = true ]; then
  if ! sudo python3 /usr/local/lib/bukae/auth-state/deploy.py verify; then fail_api_deploy auth_state_verify; fi
fi
if [ "$FEEDBACK_ENABLED" = true ]; then
  if ! sudo python3 /usr/local/lib/bukae/auth-state/deploy.py feedback_verify; then fail_api_deploy feedback_verify; fi
fi
REFERENCE_READINESS_BODY_FILE=$(mktemp /tmp/bukae-reference-readiness.XXXXXX)
reference_readiness_monotonic_ms() { awk '{print int($1 * 1000)}' /proc/uptime; }
parse_reference_readiness() {
REFERENCE_READINESS_PARSE_FAILED=0
if ! REFERENCE_READINESS_MARKERS=$(python3 - "$REFERENCE_READINESS_BODY_FILE" 2>/dev/null <<'PY'
import json
import re
import sys

INSTANT = re.compile(r"^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\.[0-9]+)?Z$")
VALID_CODES = {
    "TEMPORAL_NOT_READY", "TEMPORAL_DISABLED", "DISPATCH_MASTER_GATE_DISABLED",
    "REFERENCE_V2_GATE_DISABLED", "BACKEND_WORKER_NOT_READY",
    "TEMPORAL_FRONTEND_UNAVAILABLE", "BACKEND_POLLER_NOT_READY", "POLL_QUERY_FAILED",
    "TEMPORAL_DISPATCH_READY",
}
VALID_OBSERVATIONS = {"PASS", "QUERY_ERROR", "NOT_ATTEMPTED"}
EXPECTED_QUEUES = {
    ("reference-intelligence-lifecycle", "WORKFLOW", "BACKEND"),
    ("reference-intelligence-persistence", "ACTIVITY", "BACKEND"),
}

def is_instant(value):
    return isinstance(value, str) and INSTANT.fullmatch(value) is not None

def is_bool(value):
    return type(value) is bool

def valid_queue(queue, expected_name, expected_type, expected_owner):
    if not isinstance(queue, dict):
        return False
    if queue.get("queueName") != expected_name or queue.get("queueType") != expected_type or queue.get("owner") != expected_owner:
        return False
    if queue.get("readinessRequired") is not True or queue.get("observationStatus") not in VALID_OBSERVATIONS:
        return False
    if not is_bool(queue.get("pollerSeen")) or not is_bool(queue.get("fresh")):
        return False
    if not is_instant(queue.get("cutoffAt")):
        return False
    latest = queue.get("latestLastAccessAt")
    if latest is not None and not is_instant(latest):
        return False
    observation = queue["observationStatus"]
    if observation in {"QUERY_ERROR", "NOT_ATTEMPTED"}:
        return queue["pollerSeen"] is False and queue["fresh"] is False and latest is None
    if queue["pollerSeen"] is False:
        return queue["fresh"] is False and latest is None
    if latest is None:
        return queue["fresh"] is False
    return True

try:
    with open(sys.argv[1], encoding="utf-8") as body_file:
        body = json.load(body_file)
    if not isinstance(body, dict):
        raise ValueError("root")
    status = body["status"]
    component = body["components"]["temporalDispatchReadiness"]
    component_status = component["status"]
    details = component["details"]
    queues = details["queues"]
    if status not in {"UP", "OUT_OF_SERVICE"} or component_status not in {"UP", "OUT_OF_SERVICE"} or status != component_status:
        raise ValueError("status")
    if not isinstance(details, dict) or details["code"] not in VALID_CODES:
        raise ValueError("details")
    if not is_bool(details["masterGate"]) or not is_bool(details["referenceV2Gate"]) or not is_bool(details["latch"]):
        raise ValueError("gate")
    if not is_instant(details["observedAt"]) or not is_bool(details["backendWorkerStarted"]):
        raise ValueError("observed")
    if details["temporalGetSystemInfo"] not in {"PASS", "BLOCKED", "NOT_ATTEMPTED"}:
        raise ValueError("system_info")
    if not isinstance(queues, list) or len(queues) != 2:
        raise ValueError("queues")
    if sum(valid_queue(queue, "reference-intelligence-lifecycle", "WORKFLOW", "BACKEND") for queue in queues) != 1:
        raise ValueError("lifecycle")
    if sum(valid_queue(queue, "reference-intelligence-persistence", "ACTIVITY", "BACKEND") for queue in queues) != 1:
        raise ValueError("persistence")
    if sorted(queue.get("queueName") for queue in queues) != sorted(name for name, _, _ in EXPECTED_QUEUES):
        raise ValueError("queue_names")
    if any(queue.get("observationStatus") == "QUERY_ERROR" for queue in queues) and details["code"] != "POLL_QUERY_FAILED":
        raise ValueError("query_error_code")
    print("API_DEPLOY_READINESS_SNAPSHOT code=" + details["code"]
          + " masterGate=" + str(details["masterGate"]).lower()
          + " referenceV2Gate=" + str(details["referenceV2Gate"]).lower()
          + " latch=" + str(details["latch"]).lower()
          + " observedAt=" + details["observedAt"]
          + " backendWorkerStarted=" + str(details["backendWorkerStarted"]).lower()
          + " temporalGetSystemInfo=" + details["temporalGetSystemInfo"])
    for queue in queues:
        latest = "null" if queue["latestLastAccessAt"] is None else queue["latestLastAccessAt"]
        print("API_DEPLOY_READINESS_QUEUE queueName=" + queue["queueName"]
              + " queueType=" + queue["queueType"]
              + " owner=" + queue["owner"]
              + " readinessRequired=" + str(queue["readinessRequired"]).lower()
              + " observationStatus=" + queue["observationStatus"]
              + " pollerSeen=" + str(queue["pollerSeen"]).lower()
              + " fresh=" + str(queue["fresh"]).lower()
              + " latestLastAccessAt=" + latest
              + " cutoffAt=" + queue["cutoffAt"])
except (KeyError, TypeError, ValueError, json.JSONDecodeError):
    sys.exit(1)
PY
); then
  REFERENCE_READINESS_MARKERS="API_DEPLOY_READINESS_SNAPSHOT code=POLL_QUERY_FAILED masterGate=false referenceV2Gate=false latch=false observedAt=$(date -u +%Y-%m-%dT%H:%M:%SZ) backendWorkerStarted=false temporalGetSystemInfo=BLOCKED"
  REFERENCE_READINESS_PARSE_FAILED=1
elif [ -z "$REFERENCE_READINESS_MARKERS" ]; then
  REFERENCE_READINESS_MARKERS="API_DEPLOY_READINESS_SNAPSHOT code=POLL_QUERY_FAILED masterGate=false latch=false observedAt=$(date -u +%Y-%m-%dT%H:%M:%SZ) backendWorkerStarted=false temporalGetSystemInfo=BLOCKED"
  REFERENCE_READINESS_PARSE_FAILED=1
fi
}
REFERENCE_READINESS_DEADLINE_MS=120000
REFERENCE_READINESS_MAX_ATTEMPTS=41
REFERENCE_READINESS_START_MS=$(reference_readiness_monotonic_ms)
REFERENCE_READINESS_ATTEMPT=0
REFERENCE_READINESS_PASS=0
REFERENCE_READINESS_TIMEOUT_REASON=deadline
while :; do
  REFERENCE_READINESS_NOW_MS=$(reference_readiness_monotonic_ms)
  REFERENCE_READINESS_ELAPSED_MS=$(( REFERENCE_READINESS_NOW_MS - REFERENCE_READINESS_START_MS ))
  REFERENCE_READINESS_REMAINING_MS=$(( REFERENCE_READINESS_DEADLINE_MS - REFERENCE_READINESS_ELAPSED_MS ))
  if [ "$REFERENCE_READINESS_REMAINING_MS" -le 0 ]; then
    REFERENCE_READINESS_TIMEOUT_REASON=deadline
    break
  fi
  if [ "$REFERENCE_READINESS_ATTEMPT" -ge "$REFERENCE_READINESS_MAX_ATTEMPTS" ]; then
    REFERENCE_READINESS_TIMEOUT_REASON=attempt_limit
    break
  fi
  REFERENCE_READINESS_ATTEMPT=$(( REFERENCE_READINESS_ATTEMPT + 1 ))
  REQUEST_TIMEOUT_MS=$(( REFERENCE_READINESS_REMAINING_MS < 5000 ? REFERENCE_READINESS_REMAINING_MS : 5000 ))
  REQUEST_TIMEOUT_SECONDS=$(awk -v ms="$REQUEST_TIMEOUT_MS" 'BEGIN { printf "%.3f", ms / 1000 }')
  : > "$REFERENCE_READINESS_BODY_FILE"
  REFERENCE_READINESS_HTTP_STATUS=
  REFERENCE_READINESS_REQUEST_EXIT=0
  if REFERENCE_READINESS_HTTP_STATUS=$(timeout "${REQUEST_TIMEOUT_SECONDS}s" curl --silent --show-error --output "$REFERENCE_READINESS_BODY_FILE" --write-out '%{http_code}' http://127.0.0.1:8080/actuator/health/reference-analysis); then
    REFERENCE_READINESS_REQUEST_EXIT=0
  else
    REFERENCE_READINESS_REQUEST_EXIT=$?
  fi
  REFERENCE_READINESS=$(cat "$REFERENCE_READINESS_BODY_FILE" 2>/dev/null || true)
  REFERENCE_READINESS_REASON=not_up
  if [ "$REFERENCE_READINESS_REQUEST_EXIT" -ne 0 ]; then
    REFERENCE_READINESS_REASON=transport
    REFERENCE_READINESS_MARKERS="API_DEPLOY_READINESS_SNAPSHOT code=POLL_QUERY_FAILED masterGate=false referenceV2Gate=false latch=false observedAt=$(date -u +%Y-%m-%dT%H:%M:%SZ) backendWorkerStarted=false temporalGetSystemInfo=BLOCKED"
    REFERENCE_READINESS_PARSE_FAILED=1
  elif [ -z "$REFERENCE_READINESS" ]; then
    REFERENCE_READINESS_REASON=empty
    REFERENCE_READINESS_MARKERS="API_DEPLOY_READINESS_SNAPSHOT code=POLL_QUERY_FAILED masterGate=false referenceV2Gate=false latch=false observedAt=$(date -u +%Y-%m-%dT%H:%M:%SZ) backendWorkerStarted=false temporalGetSystemInfo=BLOCKED"
    REFERENCE_READINESS_PARSE_FAILED=1
  else
    parse_reference_readiness
    if [ "$REFERENCE_READINESS_PARSE_FAILED" = "1" ]; then REFERENCE_READINESS_REASON=schema; fi
  fi
  REFERENCE_READINESS_NOW_MS=$(reference_readiness_monotonic_ms)
  REFERENCE_READINESS_ELAPSED_MS=$(( REFERENCE_READINESS_NOW_MS - REFERENCE_READINESS_START_MS ))
  REFERENCE_READINESS_REMAINING_MS=$(( REFERENCE_READINESS_DEADLINE_MS - REFERENCE_READINESS_ELAPSED_MS ))
  if [ "$REFERENCE_READINESS_REMAINING_MS" -lt 0 ]; then REFERENCE_READINESS_REMAINING_MS=0; fi
  printf '%s\n' "$REFERENCE_READINESS_MARKERS"
  if [ "$REFERENCE_READINESS_REQUEST_EXIT" -eq 0 ] && [ "$REFERENCE_READINESS_HTTP_STATUS" = "200" ] && [ "$REFERENCE_READINESS_PARSE_FAILED" = "0" ] && python3 - "$REFERENCE_READINESS_BODY_FILE" 2>/dev/null <<'PY'
import json
import sys

try:
    with open(sys.argv[1], encoding="utf-8") as body_file:
        body = json.load(body_file)
    if body.get("status") != "UP" or body["components"]["temporalDispatchReadiness"].get("status") != "UP":
        raise ValueError("not up")
except (KeyError, TypeError, ValueError, json.JSONDecodeError):
    sys.exit(1)
PY
  then
    REFERENCE_READINESS_PASS=1
    echo 'REFERENCE_ANALYSIS_READINESS=PASS'
    break
  fi
  printf 'API_DEPLOY_READINESS_RETRY attempt=%s elapsed_ms=%s remaining_ms=%s reason=%s observed_at=%s\n' "$REFERENCE_READINESS_ATTEMPT" "$REFERENCE_READINESS_ELAPSED_MS" "$REFERENCE_READINESS_REMAINING_MS" "$REFERENCE_READINESS_REASON" "$REFERENCE_READINESS_NOW_MS"
  if [ "$REFERENCE_READINESS_REMAINING_MS" -le 0 ] || [ "$REFERENCE_READINESS_ATTEMPT" -ge "$REFERENCE_READINESS_MAX_ATTEMPTS" ]; then
    if [ "$REFERENCE_READINESS_ATTEMPT" -ge "$REFERENCE_READINESS_MAX_ATTEMPTS" ] && [ "$REFERENCE_READINESS_REMAINING_MS" -gt 0 ]; then REFERENCE_READINESS_TIMEOUT_REASON=attempt_limit; else REFERENCE_READINESS_TIMEOUT_REASON=deadline; fi
    break
  fi
  SLEEP_MS=$(( REFERENCE_READINESS_REMAINING_MS < 3000 ? REFERENCE_READINESS_REMAINING_MS : 3000 ))
  SLEEP_SECONDS=$(awk -v ms="$SLEEP_MS" 'BEGIN { printf "%.3f", ms / 1000 }')
  sleep "$SLEEP_SECONDS"
done
if [ "$REFERENCE_READINESS_PASS" != "1" ]; then
  REFERENCE_READINESS_NOW_MS=$(reference_readiness_monotonic_ms)
  REFERENCE_READINESS_ELAPSED_MS=$(( REFERENCE_READINESS_NOW_MS - REFERENCE_READINESS_START_MS ))
  REFERENCE_READINESS_REMAINING_MS=$(( REFERENCE_READINESS_DEADLINE_MS - REFERENCE_READINESS_ELAPSED_MS ))
  if [ "$REFERENCE_READINESS_REMAINING_MS" -lt 0 ]; then REFERENCE_READINESS_REMAINING_MS=0; fi
  printf 'API_DEPLOY_READINESS_TIMEOUT attempt=%s elapsed_ms=%s remaining_ms=%s reason=%s observed_at=%s\n' "$REFERENCE_READINESS_ATTEMPT" "$REFERENCE_READINESS_ELAPSED_MS" "$REFERENCE_READINESS_REMAINING_MS" "$REFERENCE_READINESS_TIMEOUT_REASON" "$REFERENCE_READINESS_NOW_MS"
  echo 'REFERENCE_ANALYSIS_READINESS=BLOCKED'
  fail_api_deploy reference_readiness
fi
[ -x "$SMOKE_PATH" ] || fail_smoke_source_sync
SMOKE_INSTALLED_SHA=$(sha256sum "$SMOKE_PATH" 2>/dev/null | awk '{print $1}') || fail_smoke_source_sync
[ "$SMOKE_INSTALLED_SHA" = "$SMOKE_SOURCE_SHA256" ] || fail_smoke_source_sync
printf '%s source_sha256=%s installed_sha256=%s\n' "$SMOKE_SYNC_PASS" "$SMOKE_SOURCE_SHA256" "$SMOKE_INSTALLED_SHA"
echo 'SMOKE_CHECK_SOURCE_SYNC=INVOKING'
"$SMOKE_PATH"
API_IMAGES_REMOVED=0
API_IMAGE_REPOSITORY='__API_IMAGE__'
API_IMAGE_DEPLOYED_REF='__API_IMAGE_REF__'
API_RUNNING_IMAGE_ID=$(sudo docker inspect --format='{{.Image}}' bukae-api-server 2>/dev/null || true)
API_DEPLOYED_IMAGE_ID=$(sudo docker image inspect --format='{{.Id}}' "${API_IMAGE_DEPLOYED_REF}" 2>/dev/null || true)
if [ -z "${API_RUNNING_IMAGE_ID}" ] || [ -z "${API_DEPLOYED_IMAGE_ID}" ] || [ "${API_RUNNING_IMAGE_ID}" != "${API_DEPLOYED_IMAGE_ID}" ]; then
  echo 'API_IMAGE_RETENTION=BLOCKED reason=RUNNING_IMAGE_MISMATCH'
  DEPLOY_PRESERVE_EVIDENCE=1
  exit 1
fi
if [ -n "$OLD_IMAGE" ] && [ "$OLD_QUARANTINED" = "1" ]; then
  OLD_IMAGE_ID=$(sudo docker image inspect --format='{{.Id}}' "$OLD_IMAGE" 2>/dev/null || true)
  if [ -z "$OLD_IMAGE_ID" ]; then
    echo 'API_IMAGE_RETENTION=BLOCKED reason=OLD_IMAGE_ID_MISSING'
    DEPLOY_PRESERVE_EVIDENCE=1
    exit 1
  fi
  if [ "$OLD_IMAGE_ID" = "$API_RUNNING_IMAGE_ID" ]; then
    OLD_QUARANTINE_RUNNING=$(sudo docker inspect --format='{{.State.Running}}' "$OLD_QUARANTINE_NAME" 2>/dev/null || true)
    if [ "$OLD_QUARANTINE_RUNNING" != 'false' ]; then
      echo 'API_IMAGE_RETENTION=BLOCKED reason=SAME_IMAGE_QUARANTINE_NOT_STOPPED'
      DEPLOY_PRESERVE_EVIDENCE=1
      exit 1
    fi
    if ! sudo docker rm "$OLD_QUARANTINE_NAME" >/dev/null 2>&1; then
      echo 'API_DEPLOY_PREVIOUS_CONTAINER=BLOCKED reason=REMOVE_FAILED'
      DEPLOY_PRESERVE_EVIDENCE=1
      exit 1
    fi
    OLD_QUARANTINED=0
    printf 'API_DEPLOY_PREVIOUS_REMOVED container=%s image=shared-running-image\n' "$OLD_QUARANTINE_NAME"
    echo 'API_IMAGE_RETENTION_SAME_IMAGE=PASS removed_image_count=0'
  else
  for API_RETENTION_CONTAINER_ID in $(sudo docker container ls -aq --filter "ancestor=${OLD_IMAGE_ID}" 2>/dev/null || true); do
    API_RETENTION_CONTAINER_NAME=$(sudo docker inspect --format='{{.Name}}' "$API_RETENTION_CONTAINER_ID" | sed 's#^/##')
    if [ "$API_RETENTION_CONTAINER_NAME" != "$OLD_QUARANTINE_NAME" ]; then
      echo 'API_IMAGE_RETENTION=BLOCKED reason=IMAGE_IN_USE'
      DEPLOY_PRESERVE_EVIDENCE=1
      exit 1
    fi
  done
  if ! sudo docker rm "$OLD_QUARANTINE_NAME" >/dev/null 2>&1; then
    echo 'API_DEPLOY_PREVIOUS_CONTAINER=BLOCKED reason=REMOVE_FAILED'
    DEPLOY_PRESERVE_EVIDENCE=1
    exit 1
  fi
  OLD_QUARANTINED=0
  if [ -n "$(sudo docker container ls -aq --filter "ancestor=${OLD_IMAGE_ID}" 2>/dev/null || true)" ]; then
    echo 'API_IMAGE_RETENTION=BLOCKED reason=IMAGE_IN_USE'
    DEPLOY_PRESERVE_EVIDENCE=1
    exit 1
  fi
  if ! sudo docker image rm "$OLD_IMAGE" >/dev/null 2>&1; then
    echo 'API_IMAGE_RETENTION=BLOCKED reason=IMAGE_REMOVE_FAILED'
    DEPLOY_PRESERVE_EVIDENCE=1
    exit 1
  fi
  API_IMAGES_REMOVED=1
  printf 'API_DEPLOY_PREVIOUS_REMOVED container=%s image=%s\n' "$OLD_QUARANTINE_NAME" "$OLD_IMAGE"
  fi
fi
echo "API_IMAGE_RETENTION=PASS removed_image_count=${API_IMAGES_REMOVED}"
COMMANDS
)

rendered_commands=$(jq -cn --arg template "$commands_template" --arg smoke_source_sha256 "$SMOKE_SOURCE_SHA256" --arg mcp_runtime_env_base64 "$mcp_runtime_env_base64" --arg auth_state_source_sha256 "$AUTH_STATE_SOURCE_SHA256" '
  ($template | split("\n") | map(
    select(length > 0)
    | reduce (env | to_entries[] | select(.key | startswith("BUKAE_SSM_"))) as $item
        (.;
         (($item.key | sub("^BUKAE_SSM_"; "") | "__" + . + "__")) as $placeholder
         | gsub($placeholder; $item.value)
        )
    | gsub("__SMOKE_SOURCE_SHA256__"; $smoke_source_sha256)
    | gsub("__AUTH_STATE_SOURCE_SHA256__"; $auth_state_source_sha256)
    | gsub("__MCP_RUNTIME_ENV_BASE64__"; $mcp_runtime_env_base64)
  ) | {commands: .})
')

if [[ "$LOCAL_RUNNER_MODE" == true ]]; then
  rendered_script=$(jq -r '.commands | join("\n")' <<<"$rendered_commands")
  exec bash -c "$rendered_script"
fi

printf '%s\n' "$rendered_commands"
