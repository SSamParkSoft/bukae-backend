#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
WORKFLOW_FILE="$ROOT_DIR/.github/workflows/deploy-api.yml"
PARAMETER_BUILDER="$ROOT_DIR/scripts/build_api_ssm_parameters.sh"

fail() {
  echo "deploy workflow contract check failed: $*" >&2
  exit 1
}

[[ -f "$WORKFLOW_FILE" ]] || fail "missing workflow file"
[[ -x "$PARAMETER_BUILDER" ]] || fail "parameter builder is not executable"

grep -Fq 'PARAMETERS_JSON=' "$WORKFLOW_FILE" || fail "workflow does not build PARAMETERS_JSON"
grep -Fq -- '--parameters "${PARAMETERS_JSON}"' "$WORKFLOW_FILE" || fail "workflow does not pass one quoted JSON argument"
if grep -Fq -- '--parameters '\''{"commands"' "$WORKFLOW_FILE"; then
  fail "workflow still contains raw single-quoted commands JSON"
fi
grep -Fq 'if ! COMMAND_ID=$(' "$WORKFLOW_FILE" || fail "send-command failure guard is missing"
grep -Fq '[[ -z "${COMMAND_ID}"' "$WORKFLOW_FILE" || fail "empty command-id guard is missing"
grep -Fq '"${COMMAND_ID}" == "None"' "$WORKFLOW_FILE" || fail "None command-id guard is missing"
grep -Fq '"${COMMAND_ID}" == "null"' "$WORKFLOW_FILE" || fail "null command-id guard is missing"
grep -Fq 'aws ssm get-command-invocation' "$WORKFLOW_FILE" || fail "bounded polling was removed"
if grep -Fq 'aws ssm ' "$PARAMETER_BUILDER"; then
  fail "parameter builder must not call AWS"
fi
grep -Fq 'exec 9>/var/lock/bukae-deploy.lock' "$PARAMETER_BUILDER" || fail "shared lock command is missing"
grep -Fq "trap 'flock -u 9 || true; exec 9>&- || true' EXIT" "$PARAMETER_BUILDER" || fail "lock release trap is missing"

send_command_line=$(grep -nF 'aws ssm send-command' "$WORKFLOW_FILE" | head -1 | cut -d: -f1)
empty_guard_line=$(grep -nF 'if [[ -z "${COMMAND_ID}"' "$WORKFLOW_FILE" | head -1 | cut -d: -f1)
poll_line=$(grep -nF 'aws ssm get-command-invocation' "$WORKFLOW_FILE" | head -1 | cut -d: -f1)
[[ -n "$send_command_line" && -n "$empty_guard_line" && -n "$poll_line" ]] || fail "command-id ordering markers are missing"
(( send_command_line < empty_guard_line && empty_guard_line < poll_line )) || fail "command-id guard is not before polling"

required_variables=(
  API_IMAGE API_IMAGE_TAG API_JAVA_MAX_RAM_PERCENTAGE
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
  SLACK_WEBHOOK_URL SUPABASE_URL SUPABASE_SERVICE_ROLE_KEY SUPABASE_BUCKET_NAME
  SUPABASE_SIGNED_URL_TTL_SECONDS CREDIT_INITIAL_GRANT CREDIT_ANALYSIS_1M
  CREDIT_GENERATION_1M CREDIT_ANALYSIS_2M CREDIT_GENERATION_2M CREDIT_ANALYSIS_3M
  CREDIT_GENERATION_3M BILLING_PURCHASE_ENABLED BILLING_PAYMENT_ADAPTER
  APP_TOSS_CLIENT_KEY APP_TOSS_SECRET_KEY APP_BILLING_RETURN_BASE_URL
  APP_BILLING_KEY_ENCRYPTION_KEY APP_BILLING_KEY_ENCRYPTION_KEY_VERSION
  PROJECT_RETENTION_REQUIRE_GENERATION_PLATFORM PROJECT_RETENTION_ENFORCEMENT_ENABLED
  PROJECT_RETENTION_PURGE_ENABLED APP_ACCOUNT_IDENTITY_PEPPER
  APP_ACCOUNT_WITHDRAWAL_ENABLED APP_ACCOUNT_WITHDRAWAL_CANARY_USER_IDS
  API_DEPLOY_MIN_AVAILABLE_MB API_DOCKER_MEMORY_LIMIT
  API_DOCKER_MEMORY_RESERVATION API_DOCKER_MEMORY_SWAP API_DOCKER_LOG_MAX_SIZE
  API_DOCKER_LOG_MAX_FILE
)

for variable_name in "${required_variables[@]}"; do
  export "${variable_name}=fixture-${variable_name}"
done

parameters_json=$($PARAMETER_BUILDER)
jq -e '
  type == "object"
  and (.commands | type == "array" and length == 25)
  and ([.commands[] | select(type != "string" or length == 0)] | length == 0)
  and ([.commands[] | select(contains("__API_") or contains("__DB_") or contains("__APP_") or contains("__SUPABASE_") or contains("__CREDIT_") or contains("__BILLING_") or contains("__PROJECT_") or contains("__GOOGLE_") or contains("__OAUTH_") or contains("__SLACK_") or contains("__TEMPORAL_") or contains("__API_DOCKER_") or contains("__APP_ACCOUNT_") or contains("__APP_TOSS_") or contains("__APP_BILLING_"))] | length == 0)
' <<<"$parameters_json" >/dev/null || fail "builder emitted invalid JSON or unresolved placeholders"

jq -e '
  .commands
  | any(contains("exec 9>/var/lock/bukae-deploy.lock"))
  and any(contains("Backend deployment lock acquisition failed"))
  and any(contains("docker pull fixture-API_IMAGE:fixture-API_IMAGE_TAG"))
  and any(contains("docker stop bukae-api-server"))
  and any(contains("docker rm bukae-api-server"))
  and any(contains("docker run -d --name bukae-api-server"))
  and any(contains("API health check failed"))
  and any(contains("monitoring/smoke-check.sh"))
  and any(contains("docker image prune"))
' <<<"$parameters_json" >/dev/null || fail "builder command contract is incomplete"

echo "deploy workflow contract check: PASS"
