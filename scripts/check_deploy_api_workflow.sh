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

if grep -Eq '^  test-api:$|^[[:space:]]+needs:[[:space:]]*test-api' "$WORKFLOW_FILE"; then
  fail "Deploy API Server must not duplicate the mandatory PR API CI test-api job"
fi
grep -Eq '^  build:$' "$WORKFLOW_FILE" || fail "hosted build job is missing"
grep -Eq '^  deploy:$' "$WORKFLOW_FILE" || fail "self-hosted deploy job is missing"
grep -Fq "if: github.ref == 'refs/heads/main' && vars.API_CD_ENABLED == 'true'" "$WORKFLOW_FILE" || fail "deploy job must be restricted to protected main and API_CD_ENABLED"
deploy_job_header=$(sed -n '/^  deploy:/,/^    steps:/p' "$WORKFLOW_FILE")
if grep -Fq 'API_CUTOVER_ENABLED' <<<"$deploy_job_header"; then
  fail "API_CUTOVER_ENABLED must not be a deploy-job condition"
fi
grep -Fq 'runs-on: ubuntu-latest' "$WORKFLOW_FILE" || fail "build must remain GitHub-hosted"
grep -Fq 'runs-on: [self-hosted, Linux, X64, bukae-production-deploy]' "$WORKFLOW_FILE" || fail "deploy runner labels are incomplete"
grep -Fq 'environment: production' "$WORKFLOW_FILE" || fail "production environment gate is missing"
grep -Fq 'cache-from: type=gha,scope=bukae-backend-api' "$WORKFLOW_FILE" || fail "unique BuildKit cache scope is missing"
grep -Fq 'cache-to: type=gha,mode=max,scope=bukae-backend-api' "$WORKFLOW_FILE" || fail "unique BuildKit cache export is missing"
grep -Fq 'uses: actions/checkout@v4' "$WORKFLOW_FILE" || fail "self-hosted deploy must check out Backend-owned assets"
grep -Fq 'Install fixed API deployment assets' "$WORKFLOW_FILE" || fail "Backend asset installation step is missing"
grep -Fq 'readonly helper_source="$GITHUB_WORKSPACE/scripts/build_api_ssm_parameters.sh"' "$WORKFLOW_FILE" || fail "Backend helper source must be this checkout"
grep -Fq 'readonly smoke_source="$GITHUB_WORKSPACE/ops/monitoring/smoke-check.sh"' "$WORKFLOW_FILE" || fail "Backend monitoring companion source must be this checkout"
grep -Fq 'sudo install -d -o root -g root -m 0755 /usr/local/lib/bukae/monitoring' "$WORKFLOW_FILE" || fail "fixed monitoring directory install is missing"
grep -Fq 'sudo install -o root -g root -m 0750 "$helper_source" "$helper_target"' "$WORKFLOW_FILE" || fail "fixed API helper install is missing"
grep -Fq 'sudo install -o root -g root -m 0750 "$smoke_source" "$smoke_target"' "$WORKFLOW_FILE" || fail "fixed monitoring companion install is missing"
grep -Fq 'sudo chown root:root "$helper_target" "$smoke_target"' "$WORKFLOW_FILE" || fail "fixed ownership command is missing"
grep -Fq 'sudo chmod 0750 "$helper_target" "$smoke_target"' "$WORKFLOW_FILE" || fail "fixed mode command is missing"
grep -Fq 'sudo systemctl daemon-reload' "$WORKFLOW_FILE" || fail "fixed daemon-reload command is missing"
grep -Fq "\$(sudo /usr/bin/stat -c '%u:%g:%a' \"\$helper_target\")" "$WORKFLOW_FILE" || fail "helper owner/mode must use the exact sudo stat command"
grep -Fq "\$(sudo /usr/bin/stat -c '%u:%g:%a' \"\$smoke_target\")" "$WORKFLOW_FILE" || fail "companion owner/mode must use the exact sudo stat command"
grep -Fq "\$(sudo /usr/bin/sha256sum \"\$helper_target\" | awk '{print \$1}')" "$WORKFLOW_FILE" || fail "helper digest must use the exact sudo sha256sum command"
grep -Fq "\$(sudo /usr/bin/sha256sum \"\$smoke_target\" | awk '{print \$1}')" "$WORKFLOW_FILE" || fail "companion digest must use the exact sudo sha256sum command"
if grep -Fq 'sudo test "$(stat ' "$WORKFLOW_FILE" || grep -Fq 'sudo test "$(sha256sum ' "$WORKFLOW_FILE"; then
  fail "root target verification must not evaluate command substitution before sudo"
fi
if grep -Eqi 'bukae-ai|install-layout|actions\.runner|bukae-github-runner' "$WORKFLOW_FILE"; then
  fail "Backend deployment may not install AI assets or manage the runner unit"
fi
grep -Fq '/usr/local/sbin/bukae-deploy-api "${API_IMAGE}@${{ needs.build.outputs.image_digest }}"' "$WORKFLOW_FILE" || fail "fixed root deploy target is missing"
grep -Fq 'if: vars.API_CUTOVER_ENABLED == '"'"'true'"'"'' "$WORKFLOW_FILE" || fail "API helper rollout must be cutover-gated"
install_line=$(grep -nF 'name: Install fixed API deployment assets' "$WORKFLOW_FILE" | cut -d: -f1)
validation_line=$(grep -nF 'name: Validate runtime input presence' "$WORKFLOW_FILE" | cut -d: -f1)
rollout_line=$(grep -nF 'name: Validate runtime inputs and deploy immutable image' "$WORKFLOW_FILE" | cut -d: -f1)
[[ -n "$install_line" && -n "$validation_line" && -n "$rollout_line" && "$install_line" -lt "$validation_line" && "$validation_line" -lt "$rollout_line" ]] || fail "asset install, input validation, and API rollout must be ordered"
install_block=$(sed -n "${install_line},$((validation_line - 1))p" "$WORKFLOW_FILE")
if grep -Eqi 'docker (pull|run|compose)|sudo --preserve-env=.*bukae-deploy-api|container (start|run)|supabase|temporal' <<<"$install_block"; then
  fail "asset installation must not pull images, invoke the helper, start containers, or access Supabase/Temporal"
fi
validation_block=$(sed -n "${validation_line},$((rollout_line - 1))p" "$WORKFLOW_FILE")
for required_name in API_JAVA_MAX_RAM_PERCENTAGE DB_HOST DB_PORT DB_NAME DB_USER DB_PASSWORD TEMPORAL_TARGET_HOST APP_INTERNAL_WORKER_PROGRESS_TOKEN APP_JWT_SECRET APP_REFRESH_TOKEN_PEPPER APP_COOKIE_SIGNING_SECRET GOOGLE_LOGIN_CLIENT_ID GOOGLE_LOGIN_CLIENT_SECRET SLACK_WEBHOOK_URL SUPABASE_URL SUPABASE_SERVICE_ROLE_KEY APP_TOSS_CLIENT_KEY APP_TOSS_SECRET_KEY APP_BILLING_KEY_ENCRYPTION_KEY APP_ACCOUNT_IDENTITY_PEPPER OAUTH_REDIRECT_URIS APP_BILLING_RETURN_BASE_URL SUPABASE_BUCKET_NAME             BILLING_PURCHASE_ENABLED BILLING_PAYMENT_ADAPTER; do
  grep -Fq "$required_name" <<<"$validation_block" || fail "pre-stop validation omits required input: $required_name"
done
grep -Fq '[[ -n "${!name:-}" ]]' <<<"$validation_block" || fail "pre-stop validation must fail on empty input"
if grep -Eqi 'sudo|bukae-deploy-api|docker (pull|run|compose)|container (start|run)|curl |wget ' <<<"$validation_block"; then
  fail "pre-stop input validation must remain names-only and no-operation"
fi
grep -Fq 'sudo --preserve-env="$preserve_env"' "$WORKFLOW_FILE" || fail "fixed preserve-env contract is missing"
grep -Fq -- "- 'ops/monitoring/smoke-check.sh'" "$WORKFLOW_FILE" || fail "workflow must deploy its installed monitoring companion"
grep -Fq -- "- 'scripts/build_api_ssm_parameters.sh'" "$WORKFLOW_FILE" || fail "workflow does not trigger for smoke builder"
grep -Fq -- "- 'scripts/check_deploy_api_workflow.sh'" "$WORKFLOW_FILE" || fail "workflow does not trigger for deploy contract checker"
if grep -Fq 'APP_TEMPORAL_COMMON_REFERENCE_V3_ENABLED' "$WORKFLOW_FILE" "$PARAMETER_BUILDER"; then
  fail "retired Common V3 execution gate must not be passed or rendered"
fi
grep -Fq "APP_TEMPORAL_REFERENCE_IDEATION_ENABLED: \${{ vars.APP_TEMPORAL_REFERENCE_IDEATION_ENABLED || 'false' }}" "$WORKFLOW_FILE" \
  || fail "workflow does not pass the independent ideation gate with default false"
[[ "$(grep -c 'APP_TEMPORAL_REFERENCE_IDEATION_ENABLED' "$WORKFLOW_FILE")" == 3 ]] \
  || fail "ideation gate must appear in env, pre-stop validation, and preserved runtime inputs"
if grep -Eqi 'aws ssm|send-command|configure-aws-credentials|EC2_API_INSTANCE_ID' "$WORKFLOW_FILE"; then
  fail "SSM/EC2 transport remains in the self-hosted workflow"
fi
if grep -Fq 'aws ssm ' "$PARAMETER_BUILDER"; then
  fail "parameter builder must not call AWS"
fi
grep -Fq 'exec 9>/var/lock/bukae-deploy.lock' "$PARAMETER_BUILDER" || fail "shared lock command is missing"
grep -Fq 'cleanup_smoke_source_sync() {' "$PARAMETER_BUILDER" || fail "source-sync cleanup function is missing"
grep -Fq 'trap cleanup_smoke_source_sync EXIT' "$PARAMETER_BUILDER" || fail "source-sync cleanup trap is missing"
grep -Fq 'flock -u 9 || true' "$PARAMETER_BUILDER" || fail "lock release is missing from cleanup"
grep -Fq 'exec 9>&- || true' "$PARAMETER_BUILDER" || fail "lock descriptor cleanup is missing"
grep -Fq 'SMOKE_SOURCE="$ROOT_DIR/ops/monitoring/smoke-check.sh"' "$PARAMETER_BUILDER" || fail "tracked smoke source is missing"
grep -Fq 'SMOKE_SOURCE="/usr/local/lib/bukae/monitoring/smoke-check.sh"' "$PARAMETER_BUILDER" || fail "installed smoke companion path is missing"
grep -Fq 'SMOKE_SOURCE_SHA256=$(sha256sum "$SMOKE_SOURCE"' "$PARAMETER_BUILDER" || fail "source digest preflight is missing"
grep -Fq 'SMOKE_PATH=/usr/local/lib/bukae/monitoring/smoke-check.sh' "$PARAMETER_BUILDER" || fail "runtime smoke companion path is missing"
if grep -Fq 'SMOKE_SOURCE_BASE64' "$PARAMETER_BUILDER" || grep -Fq '/home/ubuntu/monitoring' "$PARAMETER_BUILDER"; then
  fail "runtime helper must verify the installed smoke companion without staging a second copy"
fi
grep -Fq 'TEMPORAL_READINESS_PATH=/usr/local/sbin/bukae-temporal-only-readiness' "$PARAMETER_BUILDER" || fail "Temporal readiness preflight path is missing"
grep -Fq 'TEMPORAL_PRECHECK_ATTEMPTS=8' "$PARAMETER_BUILDER" || fail "Temporal readiness preflight bound is missing"
grep -Fq 'timeout 15s "${TEMPORAL_READINESS_PATH}"' "$PARAMETER_BUILDER" || fail "Temporal readiness timeout is missing"
TEMPORAL_AI_IMAGE_REFERENCE_PLACEHOLDER='diagnostic/disabled@sha256:0000000000000000000000000000000000000000000000000000000000000000'
[[ "${TEMPORAL_AI_IMAGE_REFERENCE_PLACEHOLDER}" =~ ^diagnostic/disabled@sha256:[0-9a-f]{64}$ ]] || fail "Temporal AI image reference placeholder format is invalid"
[[ "${#TEMPORAL_AI_IMAGE_REFERENCE_PLACEHOLDER}" -eq 91 ]] || fail "Temporal AI image reference placeholder length is invalid"
grep -Fq "sudo env AI_IMAGE_REFERENCE=${TEMPORAL_AI_IMAGE_REFERENCE_PLACEHOLDER} timeout 15s" "$PARAMETER_BUILDER" || fail "Temporal AI image reference placeholder injection is missing"
grep -Fq 'if [ "${TEMPORAL_PRECHECK_ATTEMPT}" -lt "${TEMPORAL_PRECHECK_ATTEMPTS}" ]; then sleep 2; fi' "$PARAMETER_BUILDER" || fail "Temporal readiness retry sleep is missing"
grep -Fq "TEMPORAL_PRECHECK=BLOCKED" "$PARAMETER_BUILDER" || fail "Temporal readiness fail-closed marker is missing"
grep -Fq 'TEMPORAL_PRECHECK=BLOCKED reason=%s' "$PARAMETER_BUILDER" || fail "Temporal readiness reason marker is missing"
grep -Fq 'TEMPORAL_PRECHECK_REASON_CANDIDATE' "$PARAMETER_BUILDER" || fail "Temporal readiness reason capture is missing"
grep -Fq 'BLOCKED:([a-z0-9_]+)' "$PARAMETER_BUILDER" || fail "Temporal readiness reason token contract is missing"
grep -Fq 'TEMPORAL_PRECHECK_RESULT=$(sudo env AI_IMAGE_REFERENCE=' "$PARAMETER_BUILDER" || fail "Temporal readiness stderr capture is missing"
grep -Fq ' timeout 15s "${TEMPORAL_READINESS_PATH}" 2>&1 || true)' "$PARAMETER_BUILDER" || fail "Temporal readiness stderr capture is missing"
if grep -Fq 'TEMPORAL_PRECHECK_RESULT=$(sudo env AI_IMAGE_REFERENCE=' "$PARAMETER_BUILDER" && grep -Fq ' timeout 15s "${TEMPORAL_READINESS_PATH}" 2>/dev/null' "$PARAMETER_BUILDER"; then
  fail "Temporal readiness stderr must not be discarded before parsing"
fi
grep -Fq "TEMPORAL_PRECHECK=PASS" "$PARAMETER_BUILDER" || fail "Temporal readiness success marker is missing"
if grep -Fq 'echo "${TEMPORAL_PRECHECK_RESULT}"' "$PARAMETER_BUILDER"; then
  fail "Temporal readiness output must remain sanitized"
fi
grep -Fq 'rollback_api_deploy() {' "$PARAMETER_BUILDER" || fail "bounded API rollback function is missing"
grep -Fq 'fail_api_deploy() {' "$PARAMETER_BUILDER" || fail "API deployment failure function is missing"
grep -Fq 'API_DEPLOY_ROLLBACK_ATTEMPTED' "$PARAMETER_BUILDER" || fail "API rollback attempt marker is missing"
grep -Fq 'API_DEPLOY_ROLLBACK_RESTORED' "$PARAMETER_BUILDER" || fail "API rollback restored marker is missing"
grep -Fq 'API_DEPLOY_ROLLBACK_FAILED reason=' "$PARAMETER_BUILDER" || fail "API rollback failure marker is missing"
grep -Fq 'API_DEPLOY_ROLLBACK_FAILED reason=FAILED_CONTAINER_REMOVE' "$PARAMETER_BUILDER" || fail "failed-container removal marker is missing"
grep -Fq 'API_DEPLOY_ROLLBACK_FAILED reason=RESTORED_HEALTH' "$PARAMETER_BUILDER" || fail "restored health failure marker is missing"
grep -Fq 'API_DEPLOY_FIRST_DEPLOY_NO_PREVIOUS_IMAGE' "$PARAMETER_BUILDER" || fail "first-deploy no-rollback marker is missing"
grep -Fq 'fail_api_deploy start_command' "$PARAMETER_BUILDER" || fail "start failure must enter rollback"
grep -Fq 'fail_api_deploy docker_health' "$PARAMETER_BUILDER" || fail "Docker health failure must enter rollback"
grep -Fq 'fail_api_deploy api_liveness' "$PARAMETER_BUILDER" || fail "API liveness failure must enter rollback"
grep -Fq 'fail_api_deploy reference_readiness' "$PARAMETER_BUILDER" || fail "Reference readiness failure must enter rollback"
grep -Fq 'REFERENCE_READINESS_MARKERS=' "$PARAMETER_BUILDER" || fail "readiness diagnostic marker capture is missing"
grep -Fq 'API_DEPLOY_READINESS_SNAPSHOT' "$PARAMETER_BUILDER" || fail "readiness snapshot marker is missing"
grep -Fq 'API_DEPLOY_READINESS_QUEUE' "$PARAMETER_BUILDER" || fail "readiness queue marker is missing"
for readiness_field in queueName queueType owner readinessRequired observationStatus pollerSeen fresh latestLastAccessAt cutoffAt; do
  grep -Fq "$readiness_field" "$PARAMETER_BUILDER" || fail "readiness diagnostic field is missing: $readiness_field"
done
for readiness_queue in reference-intelligence-lifecycle reference-intelligence-persistence; do
  grep -Fq "$readiness_queue" "$PARAMETER_BUILDER" || fail "required readiness queue is missing: $readiness_queue"
done
grep -Fq 'VALID_OBSERVATIONS = {"PASS", "QUERY_ERROR", "NOT_ATTEMPTED"}' "$PARAMETER_BUILDER" || fail "readiness observation status enum is missing"
grep -Fq 'component = body["components"]["temporalDispatchReadiness"]' "$PARAMETER_BUILDER" || fail "Actuator V3 nested readiness component is missing"
grep -Fq 'component_status = component["status"]' "$PARAMETER_BUILDER" || fail "Actuator V3 nested readiness status validation is missing"
grep -Fq 'details = component["details"]' "$PARAMETER_BUILDER" || fail "Actuator V3 nested readiness details path is missing"
grep -Fq 'body.get("status") != "UP"' "$PARAMETER_BUILDER" || fail "hard wrapper and nested readiness status gate is missing"
if grep -Fq 'body["details"]' "$PARAMETER_BUILDER"; then
  fail "readiness parser must not read top-level details"
fi
grep -Fq 'REFERENCE_READINESS_PARSE_FAILED=1' "$PARAMETER_BUILDER" || fail "readiness parser fail-closed marker is missing"
grep -Fq 'date -u +%Y-%m-%dT%H:%M:%SZ' "$PARAMETER_BUILDER" || fail "readiness parser fallback timestamp is missing"
grep -Fq 'REFERENCE_READINESS_DEADLINE_MS=120000' "$PARAMETER_BUILDER" || fail "hard total readiness deadline is missing"
grep -Fq 'reference_readiness_monotonic_ms()' "$PARAMETER_BUILDER" || fail "monotonic readiness clock is missing"
grep -Fq 'REQUEST_TIMEOUT_MS=$(( REFERENCE_READINESS_REMAINING_MS < 5000 ? REFERENCE_READINESS_REMAINING_MS : 5000 ))' "$PARAMETER_BUILDER" || fail "bounded readiness request timeout is missing"
grep -Fq 'REQUEST_TIMEOUT_SECONDS=$(awk -v ms="$REQUEST_TIMEOUT_MS"' "$PARAMETER_BUILDER" || fail "readiness request timeout conversion is missing"
grep -Fq 'SLEEP_SECONDS=$(awk -v ms="$SLEEP_MS"' "$PARAMETER_BUILDER" || fail "readiness sleep conversion is missing"
grep -Fq 'API_DEPLOY_READINESS_RETRY attempt=' "$PARAMETER_BUILDER" || fail "readiness retry marker is missing"
grep -Fq 'API_DEPLOY_READINESS_TIMEOUT attempt=' "$PARAMETER_BUILDER" || fail "readiness timeout marker is missing"
grep -Fq 'not_up' "$PARAMETER_BUILDER" || fail "not_up retry reason is missing"
grep -Fq 'transport' "$PARAMETER_BUILDER" || fail "transport retry reason is missing"
grep -Fq 'empty' "$PARAMETER_BUILDER" || fail "empty retry reason is missing"
grep -Fq 'schema' "$PARAMETER_BUILDER" || fail "schema retry reason is missing"
if grep -Fq 'REFERENCE_READINESS=$(sudo docker exec' "$PARAMETER_BUILDER"; then
  fail "reference readiness must not remain a single unbounded request"
fi
grep -Fq 'REFERENCE_READINESS_HTTP_STATUS=$(timeout' "$PARAMETER_BUILDER" || fail "host curl readiness status capture is missing"
grep -Fq 'curl --silent --show-error --output "$REFERENCE_READINESS_BODY_FILE" --write-out '\''%{http_code}'\''' "$PARAMETER_BUILDER" \
  || fail "host curl readiness body/status capture is missing"
if grep -F 'actuator/health/reference-analysis' "$PARAMETER_BUILDER" | grep -Eq 'docker exec|wget'; then
  fail "reference readiness must use host curl rather than container wget"
fi

readiness_budget_fixture_start_ms=1000000
readiness_budget_fixture_now_ms=1001250
readiness_budget_fixture_remaining_ms=$((120000 - (readiness_budget_fixture_now_ms - readiness_budget_fixture_start_ms)))
[[ "$readiness_budget_fixture_remaining_ms" -eq 118750 ]] || fail "readiness remaining budget fixture is invalid"
readiness_request_timeout_fixture_ms=$(( readiness_budget_fixture_remaining_ms < 5000 ? readiness_budget_fixture_remaining_ms : 5000 ))
[[ "$readiness_request_timeout_fixture_ms" -eq 5000 ]] || fail "readiness request timeout fixture is invalid"
readiness_sleep_fixture_ms=$(( readiness_budget_fixture_remaining_ms < 3000 ? readiness_budget_fixture_remaining_ms : 3000 ))
[[ "$readiness_sleep_fixture_ms" -eq 3000 ]] || fail "readiness sleep fixture is invalid"
readiness_boundary_fixture_remaining_ms=250
readiness_boundary_timeout_fixture_ms=$(( readiness_boundary_fixture_remaining_ms < 5000 ? readiness_boundary_fixture_remaining_ms : 5000 ))
readiness_boundary_sleep_fixture_ms=$(( readiness_boundary_fixture_remaining_ms < 3000 ? readiness_boundary_fixture_remaining_ms : 3000 ))
[[ "$readiness_boundary_timeout_fixture_ms" -eq 250 && "$readiness_boundary_sleep_fixture_ms" -eq 250 ]] || fail "readiness boundary conversion fixture is invalid"

readiness_v3_schema='type == "object" and (.status | IN("UP", "OUT_OF_SERVICE")) and (.components.temporalDispatchReadiness.status | IN("UP", "OUT_OF_SERVICE")) and (.status == .components.temporalDispatchReadiness.status) and (.components.temporalDispatchReadiness.details | type == "object")'
readiness_v3_up_fixture='{"status":"UP","components":{"temporalDispatchReadiness":{"status":"UP","details":{"queues":[]}}}}'
readiness_v3_missing_component_fixture='{"status":"UP","components":{}}'
readiness_v3_malformed_details_fixture='{"status":"UP","components":{"temporalDispatchReadiness":{"status":"UP","details":"invalid"}}}'
readiness_v3_degraded_component_fixture='{"status":"UP","components":{"temporalDispatchReadiness":{"status":"OUT_OF_SERVICE","details":{"queues":[]}}}}'
jq -e "$readiness_v3_schema" <<<"$readiness_v3_up_fixture" >/dev/null || fail "valid Actuator V3 wrapper/nested readiness fixture was rejected"
if jq -e "$readiness_v3_schema" <<<"$readiness_v3_missing_component_fixture" >/dev/null; then
  fail "missing Actuator V3 nested readiness component was accepted"
fi
if jq -e "$readiness_v3_schema" <<<"$readiness_v3_malformed_details_fixture" >/dev/null; then
  fail "malformed Actuator V3 nested readiness details were accepted"
fi
if jq -e "$readiness_v3_schema" <<<"$readiness_v3_degraded_component_fixture" >/dev/null; then
  fail "mismatched Actuator V3 wrapper/nested readiness status was accepted"
fi
if jq -e '.status == "UP" and .components.temporalDispatchReadiness.status == "UP"' <<<"$readiness_v3_degraded_component_fixture" >/dev/null; then
  fail "degraded Actuator V3 nested readiness status passed the hard gate"
fi
grep -Fq 'APP_TEMPORAL_REFERENCE_V2_ENABLED=true' "$PARAMETER_BUILDER" || fail "candidate V2 env flag is missing"
grep -Fq 'OLD_QUARANTINE_NAME=' "$PARAMETER_BUILDER" || fail "previous container quarantine name is missing"
grep -Fq 'API_DEPLOY_PREVIOUS_QUARANTINED name=' "$PARAMETER_BUILDER" || fail "previous container quarantine marker is missing"
grep -Fq 'sudo docker rename bukae-api-server "$OLD_QUARANTINE_NAME"' "$PARAMETER_BUILDER" || fail "previous container rename is missing"
grep -Fq 'sudo docker rename "$OLD_QUARANTINE_NAME" bukae-api-server' "$PARAMETER_BUILDER" || fail "previous container restore rename is missing"
grep -Fq 'sudo docker start bukae-api-server' "$PARAMETER_BUILDER" || fail "previous container restore start is missing"
grep -Fq 'API_DEPLOY_PREVIOUS_REMOVED container=' "$PARAMETER_BUILDER" || fail "previous container removal marker is missing"
grep -Fq 'DEPLOY_EVIDENCE_DIR=' "$PARAMETER_BUILDER" || fail "deployment evidence directory is missing"
grep -Fq 'sudo chmod 600 "$DEPLOY_EVIDENCE_DIR/old.inspect.json" "$DEPLOY_EVIDENCE_DIR/old.env" "$DEPLOY_EVIDENCE_DIR/old.log"' "$PARAMETER_BUILDER" || fail "old env evidence permissions are missing"
if grep -Fq '/tmp/bukae-api-old.env' "$PARAMETER_BUILDER"; then
  fail "fixed old env path must not be used"
fi
grep -Fq "API_IMAGE_REPOSITORY='__API_IMAGE__'" "$PARAMETER_BUILDER" || fail "API image repository retention scope is missing"
grep -Fq "API_IMAGE_DEPLOYED_REF='__API_IMAGE_REF__'" "$PARAMETER_BUILDER" || fail "deployed API image reference is missing"
grep -Fq "sudo docker inspect --format='{{.Image}}' bukae-api-server" "$PARAMETER_BUILDER" || fail "running API image identity check is missing"
grep -Fq "sudo docker image inspect --format='{{.Id}}' \"\${API_IMAGE_DEPLOYED_REF}\"" "$PARAMETER_BUILDER" || fail "deployed API image identity check is missing"
grep -Fq 'sudo docker container ls -aq --filter "ancestor=${OLD_IMAGE_ID}"' "$PARAMETER_BUILDER" || fail "superseded image in-use preflight is missing"
grep -Fq "sudo docker inspect --format='{{.State.Running}}' \"\$OLD_QUARANTINE_NAME\"" "$PARAMETER_BUILDER" || fail "same-image quarantine stopped preflight is missing"
grep -Fq 'API_IMAGE_RETENTION_SAME_IMAGE=PASS removed_image_count=0' "$PARAMETER_BUILDER" || fail "same-image retention success marker is missing"
grep -Fq 'sudo docker image rm "$OLD_IMAGE"' "$PARAMETER_BUILDER" || fail "exact superseded API image removal is missing"
grep -Fq 'API_IMAGE_RETENTION=PASS removed_image_count=${API_IMAGES_REMOVED}' "$PARAMETER_BUILDER" || fail "API image retention success marker is missing"
grep -Fq 'API_IMAGE_RETENTION=BLOCKED reason=IMAGE_IN_USE' "$PARAMETER_BUILDER" || fail "image-in-use marker is missing"
grep -Fq 'API_IMAGE_RETENTION=BLOCKED reason=IMAGE_REMOVE_FAILED' "$PARAMETER_BUILDER" || fail "image removal failure marker is missing"
grep -Fq 'API_IMAGE_RETENTION=BLOCKED reason=RUNNING_IMAGE_MISMATCH' "$PARAMETER_BUILDER" || fail "running image mismatch marker is missing"
if grep -Fq 'API_RETENTION_CANDIDATE_ID' "$PARAMETER_BUILDER"; then
  fail "retention must not iterate over the whole repository"
fi
if grep -Fq 'docker image ls --no-trunc' "$PARAMETER_BUILDER"; then
  fail "retention must not scan and remove the whole repository"
fi
if grep -Fq 'docker image prune' "$PARAMETER_BUILDER"; then
  fail "broad Docker image prune must not be used for API retention"
fi
if grep -Eq 'docker image rm[[:space:]]+(-f|--force)' "$PARAMETER_BUILDER"; then
  fail "API image retention must not force-remove images"
fi
TEMPORAL_PRECHECK_ATTEMPTS_FIXTURE=8
TEMPORAL_PRECHECK_TIMEOUT_SECONDS_FIXTURE=15
TEMPORAL_PRECHECK_SLEEP_SECONDS_FIXTURE=2
TEMPORAL_PRECHECK_BUDGET_SECONDS=$((TEMPORAL_PRECHECK_ATTEMPTS_FIXTURE * TEMPORAL_PRECHECK_TIMEOUT_SECONDS_FIXTURE + (TEMPORAL_PRECHECK_ATTEMPTS_FIXTURE - 1) * TEMPORAL_PRECHECK_SLEEP_SECONDS_FIXTURE))
[[ "$TEMPORAL_PRECHECK_BUDGET_SECONDS" -eq 134 ]] || fail "Temporal readiness timeout budget is invalid"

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
  SUPABASE_SIGNED_URL_TTL_SECONDS



  BILLING_PURCHASE_ENABLED BILLING_PAYMENT_ADAPTER
  APP_BILLING_RENEWAL_RECONCILIATION_ENABLED APP_BILLING_RENEWAL_RECONCILIATION_TARGET_ORDER_ID APP_BILLING_RENEWAL_RECONCILIATION_MAX_ATTEMPTS

  APP_TEMPORAL_REFERENCE_IDEATION_ENABLED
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

for variable_name in "${required_variables[@]}"; do
  export "${variable_name}=fixture-${variable_name}"
done
export TEMPORAL_TARGET_HOST=127.0.0.1:7233
# The recovery controls ship disabled.  These values exercise the exact
# no-op deployment rendering rather than relying on source-only greps.
export APP_BILLING_RENEWAL_RECONCILIATION_ENABLED=false
export APP_BILLING_RENEWAL_RECONCILIATION_TARGET_ORDER_ID=
export APP_BILLING_RENEWAL_RECONCILIATION_MAX_ATTEMPTS=1
export APP_TEMPORAL_REFERENCE_IDEATION_ENABLED=false
export APP_RATE_LIMIT_CAPACITY=20
export APP_RATE_LIMIT_REFILL_TOKENS_PER_SECOND=20
export SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE=10
export BILLING_SLACK_WEBHOOK_URL=

parameters_json=$($PARAMETER_BUILDER)

# Execute only the MCP env writer, never deployment commands. This protects the
# workflow -> preserved inputs -> helper -> Docker env-file boundary with fake keys.
python3 - "$WORKFLOW_FILE" "$PARAMETER_BUILDER" <<'PY_MCP'
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

workflow = Path(sys.argv[1]).read_text()
builder = sys.argv[2]
names = ["MCP_ENABLED", "MCP_AUTH_ENABLED", "MCP_ALLOWED_HOSTS", "MCP_AUTH_ISSUER",
         "MCP_AUTH_RESOURCE", "MCP_AUTH_SIGNING_KEY_JWK", "MCP_AUTH_ENCRYPTION_KEY",
         "MCP_AUTH_PREVIOUS_PUBLIC_JWKS", "MCP_DCR_ENABLED", "MCP_DCR_MAX_BODY_BYTES",
         "MCP_DCR_PER_IP_PER_MINUTE", "MCP_DCR_GLOBAL_PER_MINUTE", "MCP_DCR_MAX_CLIENTS", "MCP_IDEATION_READ_ENABLED", "MCP_REFERENCE_CREATE_ENABLED"]
public_defaults = {"MCP_ENABLED": "false", "MCP_AUTH_ENABLED": "false",
                   "MCP_ALLOWED_HOSTS": "localhost:*,127.0.0.1:*",
                   "MCP_DCR_ENABLED": "false", "MCP_DCR_MAX_BODY_BYTES": "16384",
                   "MCP_DCR_PER_IP_PER_MINUTE": "10", "MCP_DCR_GLOBAL_PER_MINUTE": "60",
                   "MCP_DCR_MAX_CLIENTS": "10000", "MCP_IDEATION_READ_ENABLED": "false", "MCP_REFERENCE_CREATE_ENABLED": "false"}
for name in names:
    source = "secrets" if name in {"MCP_AUTH_SIGNING_KEY_JWK", "MCP_AUTH_ENCRYPTION_KEY"} else "vars"
    expression = name + ": ${{ " + source + "." + name
    if name in public_defaults:
        expression += " || '" + public_defaults[name] + "'"
    expression += " }}"
    assert expression in workflow, f"MCP workflow source/default missing: {name}"
    assert sum(name in line for line in workflow.splitlines()) == 3 + (2 if name in names[3:8] else 0), f"MCP input preservation missing: {name}"

env = {key: value for key, value in os.environ.items() if not key.startswith("MCP_")}
def build(values):
    return subprocess.run([builder], env=env | values, capture_output=True, text=True)

def rendered_values(result):
    assert result.returncode == 0, result.stderr
    commands = json.loads(result.stdout)["commands"]
    writers = [command for command in commands if command.startswith("printf '%s' ")
               and "base64 --decode" in command and "tee -a /tmp/bukae-api.env" in command]
    assert len(writers) == 1, "one encoded MCP env writer required"
    # Stub sudo only for this isolated env writer; real deployment is never run.
    with tempfile.TemporaryDirectory() as directory:
        target = Path(directory) / "runtime.env"
        writer = writers[0].replace("/tmp/bukae-api.env", str(target))
        run = subprocess.run(["bash", "-c", 'sudo() { "$@"; }; ' + writer],
                             capture_output=True, text=True)
        assert run.returncode == 0 and not run.stdout and not run.stderr, "MCP writer leaked output"
        return dict(line.split("=", 1) for line in target.read_text().splitlines())

defaults = rendered_values(build({}))
assert defaults == {name: public_defaults.get(name, "") for name in names}, "unsafe MCP OFF defaults"
configured = {"MCP_ENABLED": "true", "MCP_AUTH_ENABLED": "true", "MCP_ALLOWED_HOSTS": "mcp.bukae.co.kr",
              "MCP_AUTH_ISSUER": "https://mcp.bukae.co.kr", "MCP_AUTH_RESOURCE": "https://mcp.bukae.co.kr/mcp",
              "MCP_AUTH_SIGNING_KEY_JWK": '{"kid":"fake\\key\'$(exit 99)`exit 98`__MCP_ENABLED__"}',
              "MCP_AUTH_ENCRYPTION_KEY": "fake'$(exit 97)`exit 96`\\key",
              "MCP_AUTH_PREVIOUS_PUBLIC_JWKS": '{"keys":[]}',
              "MCP_DCR_ENABLED": "true", "MCP_DCR_MAX_BODY_BYTES": "32768",
              "MCP_DCR_PER_IP_PER_MINUTE": "15", "MCP_DCR_GLOBAL_PER_MINUTE": "90",
              "MCP_DCR_MAX_CLIENTS": "20000", "MCP_IDEATION_READ_ENABLED": "true", "MCP_REFERENCE_CREATE_ENABLED": "true"}
assert rendered_values(build(configured)) == configured, "MCP env values changed or executed as shell"
configured["MCP_AUTH_PREVIOUS_PUBLIC_JWKS"] = ""
assert rendered_values(build(configured)) == configured, "previous public JWKS must remain optional"
for name in names[2:7]:
    result = build(configured | {name: ""})
    assert result.returncode != 0 and not result.stdout, f"MCP ON accepted missing {name}"
for name in [*names[:2], "MCP_DCR_ENABLED", "MCP_IDEATION_READ_ENABLED", "MCP_REFERENCE_CREATE_ENABLED"]:
    for invalid in ["TRUE", "1", "yes", ""]:
        result = build(configured | {name: invalid})
        assert result.returncode != 0 and not result.stdout, f"MCP accepted invalid flag {name}"
for flags in [("true", "false"), ("false", "true")]:
    result = build(configured | dict(zip(names[:2], flags)))
    assert result.returncode != 0 and not result.stdout, "MCP accepted inconsistent gates"
result = build({"MCP_DCR_ENABLED": "true"})
assert result.returncode != 0 and not result.stdout, "DCR requires MCP authentication"
for name, maximum in [("MCP_DCR_MAX_BODY_BYTES", 65536), ("MCP_DCR_MAX_CLIENTS", 100000),
                      ("MCP_DCR_PER_IP_PER_MINUTE", 10000), ("MCP_DCR_GLOBAL_PER_MINUTE", 10000)]:
    for invalid in ["0", "-1", "01", "1.5", "abc", str(maximum + 1)]:
        result = build(configured | {name: invalid})
        assert result.returncode != 0 and not result.stdout, f"DCR accepted invalid limit: {name}"
    assert rendered_values(build(configured | {name: str(maximum)}))[name] == str(maximum)
for name in names:
    for newline in ["\n", "\r"]:
        result = build(configured | {name: "redacted-value" + newline + "INJECTED=true"})
        assert result.returncode != 0 and not result.stdout, f"MCP accepted env injection: {name}"
        assert "redacted-value" not in result.stderr, "MCP validation leaked input"
print("MCP deployment env contract passed")
PY_MCP

# Auth credentials stay on the production host; only the opt-in flag crosses CI.
python3 - "$WORKFLOW_FILE" "$PARAMETER_BUILDER" <<'PY_AUTH_STATE'
import json
import os
from pathlib import Path
import subprocess
import sys
workflow = Path(sys.argv[1]).read_text()
builder = sys.argv[2]
source = Path(builder).read_text()
name = "APP_AUTH_STATE_ENABLED"
assert name + ": ${{ vars." + name + " || 'false' }}" in workflow
assert sum(name in line for line in workflow.splitlines()) == 3, "auth flag must reach both input lists"
assert "APP_AUTH_STATE_REDIS_PASSWORD" not in workflow, "Redis credential must not cross CI"
for path in ["scripts/deploy-auth-state-on-runner.py", "scripts/test_deploy_auth_state.py"]:
    assert "- '" + path + "'" in workflow, "auth helper must trigger deployment"
assert 'sudo install -o root -g root -m 0750 "$auth_state_source" "$auth_state_target"' in workflow
assert "$(sudo /usr/bin/stat -c '%u:%g:%a' \"$auth_state_target\")" in workflow
assert '$(sudo /usr/bin/sha256sum "$auth_state_target"' in workflow
assert "python3 scripts/test_deploy_auth_state.py" in workflow
base = dict(os.environ)
base.pop(name, None)
sentinel = "must-remain-local-redacted-auth-password"
def render(value=None):
    env = base | {"APP_AUTH_STATE_REDIS_PASSWORD": sentinel}
    if value is not None: env[name] = value
    return subprocess.run([builder], env=env, capture_output=True, text=True)
def commands(value=None):
    result = render(value)
    assert result.returncode == 0, result.stderr
    assert sentinel not in result.stdout and "APP_AUTH_STATE_REDIS_PASSWORD" not in result.stdout
    return json.loads(result.stdout)["commands"]
def position(lines, marker):
    matches = [i for i, line in enumerate(lines) if marker in line]
    assert len(matches) == 1, marker
    return matches[0]
for value in [None, "false", "true"]:
    lines = commands(value)
    effective = value or "false"
    assert "AUTH_STATE_ENABLED='" + effective + "'" in lines
    writer = next(line for line in lines if line.startswith("printf") and "APP_AUTH_STATE_ENABLED=" in line)
    for expected in [name + "=" + effective, "APP_AUTH_STATE_REDIS_HOST=127.0.0.1",
                     "APP_AUTH_STATE_REDIS_USERNAME=bukae_auth", "APP_AUTH_STATE_REDIS_COMMAND_TIMEOUT=500ms",
                     "APP_AUTH_STATE_MAX_CONCURRENT_LOADS=4"]:
        assert expected in writer, expected
    lock = position(lines, "exec 9>/var/lock/bukae-deploy.lock")
    prepare = position(lines, "deploy.py prepare")
    stop = position(lines, "sudo docker stop bukae-api-server")
    stopped = position(lines, "AUTH_STATE_DEPLOY=BLOCKED reason=PREVIOUS_API_RUNNING")
    quarantine = position(lines, "OLD_QUARANTINED=1")
    invalidate = position(lines, "deploy.py invalidate")
    start = position(lines, "if ! sudo docker run -d")
    health = position(lines, "if [ \"$HEALTHY\" != \"1\" ]; then fail_api_deploy docker_health")
    verify = position(lines, "deploy.py verify")
    remove = min(i for i, line in enumerate(lines) if 'sudo docker rm "$OLD_QUARANTINE_NAME"' in line)
    assert lock < prepare < stop < stopped < quarantine < invalidate < start < health < verify < remove
    assert "fail_api_deploy auth_state_invalidate" in lines[invalidate]
    assert "fail_api_deploy auth_state_verify" in lines[verify]
for invalid in ["", "TRUE", "1", "yes", "true;exit 99", "true\nINJECTED=true", "true\rfalse"]:
    result = render(invalid)
    assert result.returncode != 0 and not result.stdout, "invalid auth flag accepted"
for mode in ["invalidate", "verify"]:
    assert 'if [ "$AUTH_STATE_ENABLED" = true ]; then\n  ' in source
    assert 'if ! sudo python3 /usr/local/lib/bukae/auth-state/deploy.py ' + mode in source
print("Auth state deployment env/order contract passed")

feedback = "APP_FEEDBACK_ENABLED"
assert feedback + ": ${{ vars." + feedback + " || 'false' }}" in workflow
assert sum(feedback in line for line in workflow.splitlines()) == 3, "feedback flag must reach both input lists"
assert "APP_FEEDBACK_REDIS_PASSWORD" not in workflow
schema_check = "--file ops/database/2026-11-18-feedback-schema-verification.sql"
assert workflow.index(schema_check) < workflow.index('sudo --preserve-env="$preserve_env"')
assert "PGPASSWORD=\"$DB_PASSWORD\" PGCONNECT_TIMEOUT=10 PGSSLMODE=require timeout 20s" in workflow
assert "FEEDBACK_SCHEMA=BLOCKED" in workflow

def render_feedback(value=None, auth="true"):
    env = base | {name: auth, "APP_FEEDBACK_REDIS_PASSWORD": sentinel}
    env.pop(feedback, None)
    if value is not None:
        env[feedback] = value
    return subprocess.run([builder], env=env, capture_output=True, text=True)

for value in [None, "false", "true"]:
    result = render_feedback(value)
    assert result.returncode == 0, result.stderr
    assert sentinel not in result.stdout and "APP_FEEDBACK_REDIS_PASSWORD" not in result.stdout
    lines = json.loads(result.stdout)["commands"]
    effective = value or "false"
    assert "FEEDBACK_ENABLED='" + effective + "'" in lines
    writer = next(line for line in lines if line.startswith("printf") and feedback + "=" in line)
    assert feedback + "=" + effective in writer
    guard = 'if [ "$FEEDBACK_ENABLED" = true ]; then'
    prepare = position(lines, "deploy.py feedback_prepare")
    verify = position(lines, "deploy.py feedback_verify")
    remove = min(i for i, line in enumerate(lines) if 'sudo docker rm "$OLD_QUARANTINE_NAME"' in line)
    assert lines[prepare - 2] == guard and lines[verify - 1] == guard
    assert (position(lines, "Backend deployment lock acquired") < position(lines, "deploy.py prepare") < prepare <
            position(lines, "sudo docker stop bukae-api-server") < position(lines, "if ! sudo docker run -d") <
            position(lines, "Feedback gate effective env verification failed") < verify < remove)
    assert "fail_api_deploy feedback_verify" in lines[verify]
for value, auth in [("", "true"), ("true\nINJECTED=true", "true"), ("true", "false")]:
    result = render_feedback(value, auth)
    assert result.returncode != 0 and not result.stdout
print("Feedback deployment env/order contract passed")
PY_AUTH_STATE

pool_name=SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE
grep -Fq "${pool_name}: \${{ vars.${pool_name} || '10' }}" "$WORKFLOW_FILE" \
  || fail "Hikari pool workflow input must default to 10"
[[ "$(grep -c "$pool_name" "$WORKFLOW_FILE")" == 3 ]] \
  || fail "Hikari pool input must reach both required input lists"
for invalid_value in 0 -1 81 100 abc 1.5 01 '1;echo invalid' $'20\n21' $'20\r21'; do
  if env "$pool_name=$invalid_value" "$PARAMETER_BUILDER" >/dev/null 2>&1; then
    fail "builder accepted invalid Hikari pool input"
  fi
done
if env -u "$pool_name" "$PARAMETER_BUILDER" >/dev/null 2>&1; then
  fail "builder accepted missing Hikari pool input"
fi
for pool_value in 1 10 20 30 31 50 60 80; do
  pool_parameters_json=$(env "$pool_name=$pool_value" "$PARAMETER_BUILDER")
  jq -e --arg value "$pool_name=$pool_value" --arg marker "API_HIKARI_MAXIMUM_POOL_SIZE_EFFECTIVE=$pool_value" \
    'any(.commands[]; startswith("printf") and contains($value) and contains("tee -a /tmp/bukae-api.env"))
     and any(.commands[]; contains("docker inspect") and contains($value) and contains("grep -qx"))
     and any(.commands[]; contains($marker))' \
    <<<"$pool_parameters_json" >/dev/null || fail "Hikari pool runtime rendering/verification missing"
done

concurrency_name=APP_TEMPORAL_PERSISTENCE_MAX_CONCURRENT_ACTIVITIES
grep -Fq "${concurrency_name}: \${{ vars.${concurrency_name} || '16' }}" "$WORKFLOW_FILE" \
  || fail "persistence concurrency workflow input must default to 16"
[[ "$(grep -c "$concurrency_name" "$WORKFLOW_FILE")" == 3 ]] \
  || fail "persistence concurrency must reach both required input lists"
for invalid_value in 0 -1 201 abc 1.5 '16;echo invalid' $'16\n17'; do
  if env "$concurrency_name=$invalid_value" "$PARAMETER_BUILDER" >/dev/null 2>&1; then
    fail "builder accepted invalid persistence concurrency: $invalid_value"
  fi
done
for concurrency_value in 1 16 40 200; do
  concurrency_parameters_json=$(env "$concurrency_name=$concurrency_value" "$PARAMETER_BUILDER")
  jq -e --arg value "$concurrency_name=$concurrency_value" \
    'any(.commands[]; startswith("printf") and contains($value) and contains("tee -a /tmp/bukae-api.env"))' \
    <<<"$concurrency_parameters_json" >/dev/null || fail "persistence concurrency runtime rendering missing"
done

for rate_limit_name in APP_RATE_LIMIT_CAPACITY APP_RATE_LIMIT_REFILL_TOKENS_PER_SECOND; do
  grep -Fq "${rate_limit_name}: \${{ vars.${rate_limit_name} || '20' }}" "$WORKFLOW_FILE" \
    || fail "rate limit workflow input must default to 20: $rate_limit_name"
  [[ "$(grep -c "$rate_limit_name" "$WORKFLOW_FILE")" == 3 ]] \
    || fail "rate limit input must reach both required input lists: $rate_limit_name"
  for invalid_value in 0 -1 10001 abc 1.5 '1;echo invalid' $'20\n21' $'20\r21'; do
    if env "$rate_limit_name=$invalid_value" "$PARAMETER_BUILDER" >/dev/null 2>&1; then
      fail "builder accepted invalid rate limit input: $rate_limit_name"
    fi
  done
  if env -u "$rate_limit_name" "$PARAMETER_BUILDER" >/dev/null 2>&1; then
    fail "builder accepted missing rate limit input: $rate_limit_name"
  fi
done
for rate_limit_value in 20 2000 10000; do
  rate_limit_parameters_json=$(APP_RATE_LIMIT_CAPACITY="$rate_limit_value" APP_RATE_LIMIT_REFILL_TOKENS_PER_SECOND="$rate_limit_value" "$PARAMETER_BUILDER")
  for rate_limit_name in APP_RATE_LIMIT_CAPACITY APP_RATE_LIMIT_REFILL_TOKENS_PER_SECOND; do
    jq -e --arg value "$rate_limit_name=$rate_limit_value" \
      'any(.commands[]; startswith("printf") and contains($value) and contains("tee -a /tmp/bukae-api.env"))
       and any(.commands[]; startswith("for RATE_LIMIT_ENV") and contains($value))
       and any(.commands[]; contains("docker inspect") and contains("grep -qx \"$RATE_LIMIT_ENV\""))
       and any(.commands[]; contains("API_RATE_LIMIT_EFFECTIVE"))' \
      <<<"$rate_limit_parameters_json" >/dev/null \
      || fail "rate limit runtime rendering/verification missing: $rate_limit_name=$rate_limit_value"
  done
done

jq -e 'any(.commands[]; contains("BILLING_SLACK_WEBHOOK_URL="))' <<<"$parameters_json" >/dev/null \
  || fail "optional billing Slack URL must reach the runtime environment"
billing_parameters_json=$(BILLING_SLACK_WEBHOOK_URL=https://hooks.slack.test/services/billing "$PARAMETER_BUILDER")
jq -e 'any(.commands[]; contains("BILLING_SLACK_WEBHOOK_URL=https://hooks.slack.test/services/billing"))' \
  <<<"$billing_parameters_json" >/dev/null \
  || fail "configured billing Slack URL must reach the runtime environment"
[[ "$(grep -c '^            BILLING_SLACK_WEBHOOK_URL$' "$WORKFLOW_FILE")" == 2 ]] \
  || fail "both workflow input checks must allow an empty billing Slack URL"
grep -Fq 'BILLING_SLACK_WEBHOOK_URL: ${{ secrets.BILLING_SLACK_WEBHOOK_URL }}' "$WORKFLOW_FILE" \
  || fail "dedicated billing Slack repository secret is not wired"

jq -e 'all(.commands[]; (test("CREDIT_[A-Z0-9_]+|APP_TEMPORAL_REFERENCE_RECOVERY_") | not))' \
  <<<"$parameters_json" >/dev/null \
  || fail "retired credit settings must not be rendered"

stale_common_parameters_json=$(APP_TEMPORAL_COMMON_REFERENCE_V3_ENABLED=true "$PARAMETER_BUILDER")
jq -e 'all(.commands[]; contains("APP_TEMPORAL_COMMON_REFERENCE_V3_ENABLED") | not)' \
  <<<"$stale_common_parameters_json" >/dev/null \
  || fail "stale Common V3 setting must not restore retired execution configuration"

for ideation_gate in false true; do
  ideation_parameters_json=$(APP_TEMPORAL_REFERENCE_IDEATION_ENABLED="$ideation_gate" "$PARAMETER_BUILDER")
  ideation_prefix="printf '%s\\n' 'APP_TEMPORAL_REFERENCE_IDEATION_ENABLED=$ideation_gate'"
  [[ "$(jq -r --arg prefix "$ideation_prefix" '[.commands[] | select(startswith($prefix))] | length' <<<"$ideation_parameters_json")" == 1 ]] \
    || fail "builder must render ideation gate exactly once: $ideation_gate"
  jq -e --arg value "APP_TEMPORAL_REFERENCE_IDEATION_ENABLED=$ideation_gate" \
    'any(.commands[]; contains("docker inspect") and contains($value))' <<<"$ideation_parameters_json" >/dev/null \
    || fail "builder must verify effective ideation gate: $ideation_gate"
  jq -e 'all(.commands[]; contains("APP_TEMPORAL_COMMON_REFERENCE_V3_ENABLED") | not)' <<<"$ideation_parameters_json" >/dev/null \
    || fail "ideation configuration must not contain the retired common gate"
done
if APP_TEMPORAL_REFERENCE_IDEATION_ENABLED=TRUE "$PARAMETER_BUILDER" >/dev/null 2>&1; then
  fail "builder accepted an invalid ideation gate"
fi
if env -u APP_TEMPORAL_REFERENCE_IDEATION_ENABLED "$PARAMETER_BUILDER" >/dev/null 2>&1; then
  fail "builder accepted a missing ideation gate"
fi

for rendered_control in \
  'APP_BILLING_RENEWAL_RECONCILIATION_ENABLED=false' \
  'APP_BILLING_RENEWAL_RECONCILIATION_TARGET_ORDER_ID=' \
  'APP_BILLING_RENEWAL_RECONCILIATION_MAX_ATTEMPTS=1'; do
  jq -e --arg rendered_control "$rendered_control" \
    'any(.commands[]; contains($rendered_control))' <<<"$parameters_json" >/dev/null \
    || fail "builder did not render recovery control: $rendered_control"
done

fixture_tmp_dir=$(mktemp -d)
fixture_port_file="$fixture_tmp_dir/port"
fixture_body_file="$fixture_tmp_dir/body"
fixture_pid=
cleanup_fixture() {
  if [ -n "$fixture_pid" ]; then kill "$fixture_pid" >/dev/null 2>&1 || true; fi
  rm -rf "$fixture_tmp_dir"
}
trap cleanup_fixture EXIT
python3 - "$fixture_port_file" "$fixture_body_file" <<'PY' &
import json
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

port_path, body_path = sys.argv[1:]
payload = {
    "status": "OUT_OF_SERVICE",
    "components": {
        "temporalDispatchReadiness": {
            "status": "OUT_OF_SERVICE",
            "details": {
                "code": "BACKEND_WORKER_NOT_READY",
                "masterGate": True,
                "referenceV2Gate": True,
                "latch": False,
                "observedAt": "2026-08-19T08:45:44.123Z",
                "backendWorkerStarted": False,
                "temporalGetSystemInfo": "NOT_ATTEMPTED",
                "queues": [
                    {"queueName": "reference-intelligence-lifecycle", "queueType": "WORKFLOW", "owner": "BACKEND", "readinessRequired": True, "observationStatus": "NOT_ATTEMPTED", "pollerSeen": False, "fresh": False, "latestLastAccessAt": None, "cutoffAt": "2026-08-19T08:45:14.123Z"},
                    {"queueName": "reference-intelligence-persistence", "queueType": "ACTIVITY", "owner": "BACKEND", "readinessRequired": True, "observationStatus": "NOT_ATTEMPTED", "pollerSeen": False, "fresh": False, "latestLastAccessAt": None, "cutoffAt": "2026-08-19T08:45:14.123Z"},
                ],
            },
        },
    },
}
body = json.dumps(payload, separators=(",", ":"))
open(body_path, "w", encoding="utf-8").write(body)

class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        response = open(body_path, encoding="utf-8").read().encode()
        self.send_response(503)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(response)))
        self.end_headers()
        self.wfile.write(response)

    def log_message(self, *_args):
        pass

server = HTTPServer(("127.0.0.1", 0), Handler)
open(port_path, "w", encoding="utf-8").write(str(server.server_port))
server.handle_request()
PY
fixture_pid=$!
for _ in $(seq 1 50); do [ -s "$fixture_port_file" ] && break; sleep 0.02; done
[ -s "$fixture_port_file" ] || fail "503 fixture server did not start"
fixture_port=$(cat "$fixture_port_file")
emitted_fetch_index=$(jq -r '.commands | to_entries | map(select(.value | contains("REFERENCE_READINESS_HTTP_STATUS=$(timeout"))) | .[0].key // empty' <<<"$parameters_json")
[ -n "$emitted_fetch_index" ] || fail "emitted host curl readiness fragment is missing"
emitted_fetch_command=$(jq -r --argjson index "$emitted_fetch_index" '.commands[$index:($index + 6)] | join("\n")' <<<"$parameters_json")
fixture_fetch_command=${emitted_fetch_command//127.0.0.1:8080/127.0.0.1:${fixture_port}}
REFERENCE_READINESS_BODY_FILE=$(mktemp)
REQUEST_TIMEOUT_SECONDS=5.000
eval "$fixture_fetch_command"
fixture_body=$(cat "$fixture_body_file")
[[ "$REFERENCE_READINESS_REQUEST_EXIT" -eq 0 ]] || fail "503 fixture curl transport failed"
[[ "$REFERENCE_READINESS_HTTP_STATUS" == "503" ]] || fail "503 fixture status was not preserved: $REFERENCE_READINESS_HTTP_STATUS"
[[ "$REFERENCE_READINESS" == "$fixture_body" ]] || fail "503 fixture body was not preserved exactly"
[[ "$REFERENCE_READINESS" == *'"status":"OUT_OF_SERVICE"'* ]] || fail "503 fixture body is not the expected Actuator response"
if jq -e '.status == "UP" and .components.temporalDispatchReadiness.status == "UP"' <<<"$REFERENCE_READINESS" >/dev/null; then
  fail "HTTP 503 fixture crossed the hard readiness gate"
fi
rm -f "$REFERENCE_READINESS_BODY_FILE"
REFERENCE_READINESS_BODY_FILE=
wait "$fixture_pid"
fixture_pid=

readiness_v3_up_fixture='{"status":"UP","components":{"temporalDispatchReadiness":{"status":"UP","details":{"code":"TEMPORAL_DISPATCH_READY","masterGate":true,"referenceV2Gate":true,"latch":true,"observedAt":"2026-08-19T08:45:44.123Z","backendWorkerStarted":true,"temporalGetSystemInfo":"PASS","queues":[{"queueName":"reference-intelligence-lifecycle","queueType":"WORKFLOW","owner":"BACKEND","readinessRequired":true,"observationStatus":"PASS","pollerSeen":true,"fresh":true,"latestLastAccessAt":"2026-08-19T08:45:39.123Z","cutoffAt":"2026-08-19T08:45:14.123Z"},{"queueName":"reference-intelligence-persistence","queueType":"ACTIVITY","owner":"BACKEND","readinessRequired":true,"observationStatus":"PASS","pollerSeen":true,"fresh":true,"latestLastAccessAt":"2026-08-19T08:45:39.123Z","cutoffAt":"2026-08-19T08:45:14.123Z"}]}}}}'
if jq -r '.commands[]' <<<"$parameters_json" | grep -Eq '(^|[[:space:]])jq([[:space:]]|$)'; then
  fail "emitted deployment command still requires jq at runtime"
fi
readiness_parser_file="$fixture_tmp_dir/readiness-parser.py"
readiness_up_check_file="$fixture_tmp_dir/readiness-up-check.py"
emitted_command_file="$fixture_tmp_dir/emitted-command.sh"
jq -r '.commands[]' <<<"$parameters_json" > "$emitted_command_file"
python3 - "$readiness_parser_file" "$readiness_up_check_file" "$emitted_command_file" <<'PY'
import sys

command = open(sys.argv[3], encoding="utf-8").read()
needle = "python3 - \"$REFERENCE_READINESS_BODY_FILE\" 2>/dev/null <<'PY'\n"
starts = []
offset = 0
while True:
    position = command.find(needle, offset)
    if position < 0:
        break
    starts.append(position + len(needle))
    offset = position + len(needle)
if len(starts) < 2:
    raise SystemExit("emitted Python readiness programs are missing")
parser_start = starts[0]
parser_end = command.find("\nPY\n", parser_start)
up_start = starts[-1]
up_end = command.find("\nPY\n", up_start)
if parser_end < 0 or up_end < 0:
    raise SystemExit("emitted Python readiness program terminator is missing")
with open(sys.argv[1], "w", encoding="utf-8") as parser_file:
    parser_file.write(command[parser_start:parser_end] + "\n")
with open(sys.argv[2], "w", encoding="utf-8") as up_file:
    up_file.write(command[up_start:up_end] + "\n")
PY
runtime_bin=$(mktemp -d)
runtime_python=$(command -v python3)
ln -s "$runtime_python" "$runtime_bin/python3"
readiness_up_body_file=$(mktemp)
printf '%s' "$readiness_v3_up_fixture" > "$readiness_up_body_file"
PATH="$runtime_bin" python3 "$readiness_parser_file" "$readiness_up_body_file" > "$runtime_bin/up.markers" \
  || fail "emitted Python readiness parser rejected valid UP fixture"
grep -Fq 'API_DEPLOY_READINESS_SNAPSHOT code=TEMPORAL_DISPATCH_READY' "$runtime_bin/up.markers" \
  || fail "emitted Python readiness parser did not produce the UP snapshot marker"
[[ "$(grep -Fc 'API_DEPLOY_READINESS_QUEUE queueName=' "$runtime_bin/up.markers")" -eq 2 ]] \
  || fail "emitted Python readiness parser did not produce both Backend queue markers"
PATH="$runtime_bin" python3 "$readiness_up_check_file" "$readiness_up_body_file" \
  || fail "emitted Python UP check rejected valid UP fixture"
printf '%s' "$fixture_body" > "$readiness_up_body_file"
if PATH="$runtime_bin" python3 "$readiness_up_check_file" "$readiness_up_body_file"; then
  fail "emitted Python UP check accepted blocked/OUT_OF_SERVICE fixture"
fi
printf '%s' '{"status":"UP","components":' > "$readiness_up_body_file"
if PATH="$runtime_bin" python3 "$readiness_parser_file" "$readiness_up_body_file" >/dev/null 2>&1; then
  fail "emitted Python parser accepted malformed fixture"
fi
rm -rf "$runtime_bin" "$readiness_up_body_file"
runtime_bin=
readiness_up_body_file=
jq -e '
  type == "object"
  and (.commands | type == "array")
  and (.commands as $commands
    | ($commands | length > 0)
    and ([$commands[] | select(type != "string" or length == 0)] | length == 0)
    and ([$commands[] | select(contains("[["))] | length == 0)
    and ([$commands[] | select(contains("__API_") or contains("__DB_") or contains("__APP_") or contains("__SUPABASE_") or contains("__CREDIT_") or contains("__BILLING_") or contains("__PROJECT_") or contains("__GOOGLE_") or contains("__OAUTH_") or contains("__SLACK_") or contains("__TEMPORAL_") or contains("__API_DOCKER_") or contains("__APP_ACCOUNT_") or contains("__APP_TOSS_") or contains("__APP_BILLING_") or test("__SMOKE_CHECK_|__SMOKE_SOURCE_(SHA256|BASE64)__|BASE64_SOURCE_BYTES"))] | length == 0)
    and any($commands[]; contains("exec 9>/var/lock/bukae-deploy.lock"))
    and any($commands[]; contains("Backend deployment lock acquired"))
    and any($commands[]; contains("SMOKE_CHECK_SOURCE_SYNC=PASS"))
    and any($commands[]; contains("SMOKE_CHECK_SOURCE_SYNC=FAIL reason=PROVENANCE"))
    and any($commands[]; contains("SMOKE_CHECK_SOURCE_SYNC=INVOKING"))
    and any($commands[]; contains("APP_TEMPORAL_DISPATCH_ENABLED=true"))
    and any($commands[]; contains("APP_TEMPORAL_REFERENCE_V2_ENABLED=true"))
    and all($commands[]; contains("APP_TEMPORAL_COMMON_REFERENCE_V3_ENABLED") | not)
    and any($commands[]; contains("API_DEPLOY_PREVIOUS_QUARANTINED name="))
    and any($commands[]; contains("API_DEPLOY_PREVIOUS_REMOVED container="))
    and any($commands[]; contains("DEPLOY_EVIDENCE_DIR="))
    and any($commands[]; contains("API_DEPLOY_ROLLBACK_ATTEMPTED"))
    and any($commands[]; contains("API_DEPLOY_ROLLBACK_RESTORED"))
    and any($commands[]; contains("API_DEPLOY_ROLLBACK_FAILED reason="))
    and any($commands[]; contains("API_DEPLOY_ROLLBACK_FAILED reason=FAILED_CONTAINER_REMOVE"))
    and any($commands[]; contains("API_DEPLOY_FIRST_DEPLOY_NO_PREVIOUS_IMAGE"))
    and any($commands[]; contains("APP_TEMPORAL_TARGET=127.0.0.1:7233"))
    and any($commands[]; contains("APP_TEMPORAL_TARGET contract mismatch (redacted)"))
    and any($commands[]; contains("/actuator/health/liveness"))
    and any($commands[]; contains("/actuator/health/reference-analysis"))
    and any($commands[]; contains("REFERENCE_ANALYSIS_READINESS=BLOCKED"))
    and any($commands[]; contains("/usr/local/lib/bukae/monitoring/smoke-check.sh"))
    and any($commands[]; contains("sha256sum"))
    and ([$commands[] | select(contains("/home/ubuntu/monitoring/smoke-check.sh"))] | length == 0)
    and any($commands[]; contains("API_IMAGE_RETENTION=PASS removed_image_count=${API_IMAGES_REMOVED}"))
    and any($commands[]; contains("API_IMAGE_RETENTION_SAME_IMAGE=PASS removed_image_count=0"))
    and any($commands[]; contains("API_IMAGE_RETENTION=BLOCKED reason=RUNNING_IMAGE_MISMATCH"))
    and any($commands[]; contains("API_IMAGE_RETENTION=BLOCKED reason=IMAGE_IN_USE"))
    and any($commands[]; contains("API_IMAGE_RETENTION=BLOCKED reason=IMAGE_REMOVE_FAILED"))
    and any($commands[]; contains("docker container ls -aq --filter"))
    and any($commands[]; contains("docker image rm \"$OLD_IMAGE\""))
    and ([$commands[] | select(contains("docker image prune"))] | length == 0)
    and ([$commands[] | select(test("docker image rm[[:space:]]+(-f|--force)"))] | length == 0))
' <<<"$parameters_json" >/dev/null || fail "builder emitted invalid or incomplete source-sync contract"

command_index() {
  local marker="$1"
  jq -r --arg marker "$marker" '.commands | to_entries | map(select(.value | contains($marker)) | .key) | .[0] // empty' <<<"$parameters_json"
}

command_index_last() {
  local marker="$1"
  jq -r --arg marker "$marker" '.commands | to_entries | map(select(.value | contains($marker)) | .key) | .[-1] // empty' <<<"$parameters_json"
}

lock_index=$(command_index 'Backend deployment lock acquired')
health_index=$(command_index 'API health check passed: docker=$DOCKER_HEALTH')
readiness_index=$(command_index "echo 'REFERENCE_ANALYSIS_READINESS=PASS'")
readiness_body_index=$(command_index 'REFERENCE_READINESS_HTTP_STATUS=$(timeout')
readiness_marker_index=$(command_index_last 'REFERENCE_READINESS_MARKERS=')
readiness_parser_failure_index=$(command_index_last 'REFERENCE_READINESS_PARSE_FAILED=1')
temporal_precheck_index=$(command_index 'TEMPORAL_PRECHECK=PASS')
api_stop_index=$(command_index 'sudo docker stop bukae-api-server')
quarantine_index=$(command_index 'API_DEPLOY_PREVIOUS_QUARANTINED name=')
api_start_index=$(command_index '--env-file "$API_RUNTIME_ENV_PATH"')
smoke_invocation_marker='SMOKE_CHECK_SOURCE_SYNC=INVOKING'
smoke_index=$(command_index "$smoke_invocation_marker")
retention_index=$(command_index 'API_IMAGE_RETENTION=PASS removed_image_count=${API_IMAGES_REMOVED}')
start_failure_index=$(command_index 'fail_api_deploy start_command')
health_failure_index=$(command_index 'fail_api_deploy docker_health')
liveness_index=$(command_index 'API_LIVENESS=')
liveness_failure_index=$(command_index 'fail_api_deploy api_liveness')
reference_failure_index=$(command_index 'fail_api_deploy reference_readiness')
rollback_index=$(command_index 'API_DEPLOY_ROLLBACK_ATTEMPTED')
rollback_remove_index=$(command_index 'sudo docker rm -f bukae-api-server >/dev/null 2>&1 || true')
removal_check_index=$(command_index 'REMOVAL_INSPECT_STATUS=0')
previous_state_index=$(command_index 'if [ -z "$OLD_IMAGE" ] || [ "$OLD_QUARANTINED" != "1" ]; then')
first_deploy_index=$(command_index 'API_DEPLOY_FIRST_DEPLOY_NO_PREVIOUS_IMAGE')
rollback_restored_index=$(command_index 'API_DEPLOY_ROLLBACK_RESTORED')
previous_remove_index=$(command_index_last 'API_DEPLOY_PREVIOUS_REMOVED container=')
image_remove_index=$(command_index 'sudo docker image rm "$OLD_IMAGE"')
[[ "$(grep -Ec 'fail_api_deploy (start_command|docker_health|api_liveness|reference_readiness)' "$PARAMETER_BUILDER")" == "4" ]] || fail "all four deployment failure sites must use the common rollback path"
[[ -n "$lock_index" && -n "$health_index" && -n "$readiness_index" && -n "$readiness_body_index" && -n "$readiness_marker_index" && -n "$readiness_parser_failure_index" && -n "$temporal_precheck_index" && -n "$api_stop_index" && -n "$quarantine_index" && -n "$api_start_index" && -n "$start_failure_index" && -n "$health_failure_index" && -n "$liveness_index" && -n "$liveness_failure_index" && -n "$reference_failure_index" && -n "$rollback_index" && -n "$rollback_remove_index" && -n "$removal_check_index" && -n "$previous_state_index" && -n "$first_deploy_index" && -n "$rollback_restored_index" && -n "$smoke_index" && -n "$retention_index" && -n "$previous_remove_index" && -n "$image_remove_index" ]] || fail "smoke companion ordering markers are missing"
(( lock_index < temporal_precheck_index && temporal_precheck_index < api_stop_index && api_stop_index <= quarantine_index && quarantine_index < api_start_index && api_start_index < health_index && health_index < readiness_body_index && readiness_body_index < readiness_marker_index && readiness_marker_index < readiness_index && readiness_parser_failure_index < reference_failure_index && readiness_index < smoke_index && smoke_index < image_remove_index && image_remove_index < previous_remove_index && previous_remove_index < retention_index )) || fail "smoke companion command order is invalid"
(( rollback_index < rollback_remove_index && rollback_remove_index < removal_check_index && removal_check_index < previous_state_index && previous_state_index < first_deploy_index && rollback_index < api_start_index && api_start_index <= start_failure_index && health_index < health_failure_index && health_index < liveness_index && liveness_index <= liveness_failure_index && liveness_index < readiness_index && readiness_index <= reference_failure_index && reference_failure_index < smoke_index && rollback_restored_index > rollback_index )) || fail "health/readiness rollback control order is invalid"
[[ "$(jq -r --arg marker "$smoke_invocation_marker" '[.commands[] | select(contains($marker))] | length' <<<"$parameters_json")" == "1" ]] || fail "smoke invocation must occur exactly once"
[[ "$(jq -r '[.commands[] | select(contains("API_IMAGE_RETENTION=PASS removed_image_count=${API_IMAGES_REMOVED}"))] | length' <<<"$parameters_json")" == "1" ]] || fail "API image retention must occur exactly once"

echo "deploy workflow contract check: PASS"
