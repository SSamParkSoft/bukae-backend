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
install_line=$(grep -nF 'name: Install fixed API deployment assets' "$workflow" | cut -d: -f1)
rollout_line=$(grep -nF 'name: Validate runtime inputs and deploy immutable image' "$workflow" | cut -d: -f1)
[[ -n "$install_line" && -n "$rollout_line" && "$install_line" -lt "$rollout_line" ]] || fail "asset install must precede API rollout"
install_block=$(sed -n "${install_line},$((rollout_line - 1))p" "$workflow")
if grep -Eqi 'docker (pull|run|compose)|sudo --preserve-env=.*bukae-deploy-api|container (start|run)|supabase|temporal' <<<"$install_block"; then
  fail "asset install must not pull images, invoke the helper, start containers, or access Supabase/Temporal"
fi
grep -Fq 'runs-on: [self-hosted, Linux, X64, bukae-production-deploy]' "$workflow" || fail "runner label gate missing"
if grep -Eqi 'aws ssm|send-command|configure-aws-credentials' "$workflow"; then
  fail "obsolete SSM transport remains"
fi

echo 'lightsail deploy contract: PASS'
