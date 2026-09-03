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
grep -Fq 'Install fixed API deployment assets' "$workflow" || fail "Backend asset install step missing"
grep -Fq 'readonly helper_source="$GITHUB_WORKSPACE/scripts/build_api_ssm_parameters.sh"' "$workflow" || fail "Backend helper must come from its own checkout"
grep -Fq 'readonly smoke_source="$GITHUB_WORKSPACE/ops/monitoring/smoke-check.sh"' "$workflow" || fail "monitoring companion must come from its own checkout"
grep -Fq 'sudo install -o root -g root -m 0750 "$helper_source" "$helper_target"' "$workflow" || fail "root-owned helper install missing"
grep -Fq 'sudo install -o root -g root -m 0750 "$smoke_source" "$smoke_target"' "$workflow" || fail "root-owned companion install missing"
grep -Fq 'sudo chown root:root "$helper_target" "$smoke_target"' "$workflow" || fail "fixed ownership command missing"
grep -Fq 'sudo chmod 0750 "$helper_target" "$smoke_target"' "$workflow" || fail "fixed mode command missing"
grep -Fq 'sudo systemctl daemon-reload' "$workflow" || fail "daemon-reload command missing"
grep -Fq "sudo test \"\$(stat -c '%u:%g:%a' \"\$helper_target\")\" = '0:0:750'" "$workflow" || fail "helper ownership/mode verification missing"
grep -Fq "sudo test \"\$(stat -c '%u:%g:%a' \"\$smoke_target\")\" = '0:0:750'" "$workflow" || fail "companion ownership/mode verification missing"
if grep -Eqi 'bukae-ai|install-layout|actions\.runner|bukae-github-runner' "$workflow"; then
  fail "Backend workflow must not install AI assets or manage the runner"
fi
grep -Fq 'sudo --preserve-env="$preserve_env"' "$workflow" || fail "preserve-env invocation missing"
grep -Fq 'runs-on: [self-hosted, Linux, X64, bukae-production-deploy]' "$workflow" || fail "runner label gate missing"
if grep -Eqi 'aws ssm|send-command|configure-aws-credentials' "$workflow"; then
  fail "obsolete SSM transport remains"
fi

echo 'lightsail deploy contract: PASS'
