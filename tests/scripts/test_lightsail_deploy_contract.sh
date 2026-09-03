#!/usr/bin/env bash
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
helper="$root/scripts/build_api_ssm_parameters.sh"
workflow="$root/.github/workflows/deploy-api.yml"

fail() { echo "lightsail deploy contract failed: $*" >&2; exit 1; }

if "$helper" 'example/api:latest' >/dev/null 2>&1; then
  fail "mutable image reference was accepted"
fi
if "$helper" 'example/api@sha256:xyz' >/dev/null 2>&1; then
  fail "malformed immutable image reference was accepted"
fi
grep -Fq '/usr/local/lib/bukae/monitoring/smoke-check.sh' "$helper" || fail "fixed smoke companion missing"
grep -Fq 'SMOKE_PATH=/usr/local/lib/bukae/monitoring/smoke-check.sh' "$helper" || fail "fixed smoke companion runtime path missing"
if grep -Fq '/home/ubuntu/monitoring' "$helper" || grep -Fq 'SMOKE_SOURCE_BASE64' "$helper"; then
  fail "helper must verify the installed smoke companion instead of staging a second copy"
fi
grep -Fq 'API_RUNTIME_ENV_PATH=${API_RUNTIME_ENV_DIR}/runtime.env' "$helper" || fail "fixed runtime env path missing"
grep -Fq 'uses: actions/checkout@v4' "$workflow" || fail "self-hosted deployment must check out Backend-owned sources"
grep -Fq "if: github.ref == 'refs/heads/main' && vars.API_CD_ENABLED == 'true'" "$workflow" || fail "deploy job must require protected main and API_CD_ENABLED"
deploy_job_header=$(sed -n '/^  deploy:/,/^    steps:/p' "$workflow")
if grep -Fq 'API_CUTOVER_ENABLED' <<<"$deploy_job_header"; then
  fail "API_CUTOVER_ENABLED must not gate the entire deploy job"
fi
grep -Fq 'Install fixed API deployment assets' "$workflow" || fail "Backend asset install step missing"
grep -Fq 'readonly helper_source="$GITHUB_WORKSPACE/scripts/build_api_ssm_parameters.sh"' "$workflow" || fail "Backend helper must come from its own checkout"
grep -Fq 'readonly smoke_source="$GITHUB_WORKSPACE/ops/monitoring/smoke-check.sh"' "$workflow" || fail "monitoring companion must come from its own checkout"
grep -Fq 'sudo install -o root -g root -m 0750 "$helper_source" "$helper_target"' "$workflow" || fail "root-owned helper install missing"
grep -Fq 'sudo install -o root -g root -m 0750 "$smoke_source" "$smoke_target"' "$workflow" || fail "root-owned companion install missing"
grep -Fq 'sudo chown root:root "$helper_target" "$smoke_target"' "$workflow" || fail "fixed ownership command missing"
grep -Fq 'sudo chmod 0750 "$helper_target" "$smoke_target"' "$workflow" || fail "fixed mode command missing"
grep -Fq 'sudo systemctl daemon-reload' "$workflow" || fail "daemon-reload command missing"
grep -Fq "\$(sudo /usr/bin/stat -c '%u:%g:%a' \"\$helper_target\")" "$workflow" || fail "helper owner/mode verification must use exact sudo stat"
grep -Fq "\$(sudo /usr/bin/stat -c '%u:%g:%a' \"\$smoke_target\")" "$workflow" || fail "companion owner/mode verification must use exact sudo stat"
grep -Fq "\$(sudo /usr/bin/sha256sum \"\$helper_target\" | awk '{print \$1}')" "$workflow" || fail "helper digest verification must use exact sudo sha256sum"
grep -Fq "\$(sudo /usr/bin/sha256sum \"\$smoke_target\" | awk '{print \$1}')" "$workflow" || fail "companion digest verification must use exact sudo sha256sum"
if grep -Fq 'sudo test "$(stat ' "$workflow" || grep -Fq 'sudo test "$(sha256sum ' "$workflow"; then
  fail "root target verification must not run substitutions outside sudo"
fi
if grep -Eqi 'bukae-ai|install-layout|actions\.runner|bukae-github-runner' "$workflow"; then
  fail "Backend workflow must not install AI assets or manage the runner"
fi
grep -Fq 'sudo --preserve-env="$preserve_env"' "$workflow" || fail "preserve-env invocation missing"
grep -Fq 'if: vars.API_CUTOVER_ENABLED == '"'"'true'"'"'' "$workflow" || fail "API rollout must be cutover-gated"
grep -Fq 'POSTGRES_HOST="$DB_HOST"' "$workflow" || fail "stale gate must map DB_HOST"
grep -Fq 'POSTGRES_PORT="$DB_PORT"' "$workflow" || fail "stale gate must map DB_PORT"
grep -Fq 'POSTGRES_DB="$DB_NAME"' "$workflow" || fail "stale gate must map DB_NAME"
grep -Fq 'POSTGRES_USER="$DB_USER"' "$workflow" || fail "stale gate must map DB_USER"
grep -Fq 'POSTGRES_PASSWORD="$DB_PASSWORD"' "$workflow" || fail "stale gate must map DB_PASSWORD"
grep -Fq 'bash ops/lightsail/check-dispatchable-zero.sh' "$workflow" || fail "cutover rollout must execute stale-dispatch gate"
install_line=$(grep -nF 'name: Install fixed API deployment assets' "$workflow" | cut -d: -f1)
validation_line=$(grep -nF 'name: Validate runtime input presence' "$workflow" | cut -d: -f1)
gate_step_line=$(grep -nF 'name: Run expanded stale-dispatch gate' "$workflow" | cut -d: -f1)
rollout_line=$(grep -nF 'name: Validate runtime inputs and deploy immutable image' "$workflow" | cut -d: -f1)
[[ -n "$install_line" && -n "$validation_line" && -n "$gate_step_line" && -n "$rollout_line" && "$install_line" -lt "$validation_line" && "$validation_line" -lt "$gate_step_line" && "$gate_step_line" -lt "$rollout_line" ]] || fail "asset install, input validation, stale gate, and API rollout must be ordered"
install_block=$(sed -n "${install_line},$((validation_line - 1))p" "$workflow")
if grep -Eqi 'docker (pull|run|compose)|sudo --preserve-env=.*bukae-deploy-api|container (start|run)|supabase|temporal' <<<"$install_block"; then
  fail "asset install must not pull images, invoke the helper, start containers, or access Supabase/Temporal"
fi
validation_block=$(sed -n "${validation_line},$((gate_step_line - 1))p" "$workflow")
for required_name in API_JAVA_MAX_RAM_PERCENTAGE DB_HOST DB_PORT DB_NAME DB_USER DB_PASSWORD TEMPORAL_TARGET_HOST APP_INTERNAL_WORKER_PROGRESS_TOKEN APP_JWT_SECRET APP_REFRESH_TOKEN_PEPPER APP_COOKIE_SIGNING_SECRET GOOGLE_LOGIN_CLIENT_ID GOOGLE_LOGIN_CLIENT_SECRET SLACK_WEBHOOK_URL SUPABASE_URL SUPABASE_SERVICE_ROLE_KEY APP_TOSS_CLIENT_KEY APP_TOSS_SECRET_KEY APP_BILLING_KEY_ENCRYPTION_KEY APP_ACCOUNT_IDENTITY_PEPPER OAUTH_REDIRECT_URIS APP_BILLING_RETURN_BASE_URL SUPABASE_BUCKET_NAME CREDIT_INITIAL_GRANT CREDIT_ANALYSIS_1M CREDIT_GENERATION_1M CREDIT_ANALYSIS_2M CREDIT_GENERATION_2M CREDIT_ANALYSIS_3M CREDIT_GENERATION_3M CREDIT_REFERENCE_ANALYSIS_1M CREDIT_REFERENCE_ANALYSIS_2M CREDIT_REFERENCE_ANALYSIS_3M CREDIT_REFERENCE_PROMPT_UNLOCK CREDIT_REFERENCE_REPORT_UNLOCK BILLING_PURCHASE_ENABLED BILLING_PAYMENT_ADAPTER; do
  grep -Fq "$required_name" <<<"$validation_block" || fail "pre-stop validation omits required input: $required_name"
done
grep -Fq '[[ -n "${!name:-}" ]]' <<<"$validation_block" || fail "pre-stop validation must fail on empty input"
if grep -Eqi 'sudo|bukae-deploy-api|docker (pull|run|compose)|container (start|run)|curl |wget ' <<<"$validation_block"; then
  fail "pre-stop input validation must remain names-only and no-operation"
fi
gate_block=$(sed -n "${gate_step_line},$((rollout_line - 1))p" "$workflow")
grep -Fq "if: vars.STALE_GATE_ENABLED == 'true' || vars.API_CUTOVER_ENABLED == 'true'" <<<"$gate_block" || fail "stale gate must run for gate-only or API-cutover execution"
grep -Fq 'bash ops/lightsail/check-dispatchable-zero.sh' <<<"$gate_block" || fail "stale gate step must execute aggregate gate"
if grep -Eqi 'sudo|bukae-deploy-api|docker|container|temporal|supabase|curl|wget' <<<"$gate_block"; then
  fail "stale gate must remain no-start and no-operation"
fi
rollout_block=$(sed -n "${rollout_line},$ p" "$workflow")
grep -Fq 'sudo --preserve-env="$preserve_env" /usr/local/sbin/bukae-deploy-api "${API_IMAGE}@${{ needs.build.outputs.image_digest }}"' <<<"$rollout_block" || fail "API helper rollout missing"
grep -Fq 'runs-on: [self-hosted, Linux, X64, bukae-production-deploy]' "$workflow" || fail "runner label gate missing"
if grep -Eqi 'aws ssm|send-command|configure-aws-credentials' "$workflow"; then
  fail "obsolete SSM transport remains"
fi

echo 'lightsail deploy contract: PASS'
