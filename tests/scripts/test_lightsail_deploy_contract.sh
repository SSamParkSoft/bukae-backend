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
grep -Fq 'sudo --preserve-env="$preserve_env"' "$workflow" || fail "preserve-env invocation missing"
grep -Fq 'runs-on: [self-hosted, Linux, X64, bukae-production-deploy]' "$workflow" || fail "runner label gate missing"
if grep -Eqi 'aws ssm|send-command|configure-aws-credentials' "$workflow"; then
  fail "obsolete SSM transport remains"
fi

echo 'lightsail deploy contract: PASS'
