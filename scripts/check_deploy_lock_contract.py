#!/usr/bin/env python3
"""Fail closed if the API SSM deployment does not hold the shared host lock."""

from pathlib import Path


ROOT = Path(__file__).parents[1]
WORKFLOW = ROOT / ".github/workflows/deploy-api.yml"
PARAMETER_BUILDER = ROOT / "scripts/build_api_ssm_parameters.sh"


def main() -> None:
    workflow_text = WORKFLOW.read_text(encoding="utf-8")
    builder_text = PARAMETER_BUILDER.read_text(encoding="utf-8")
    required = (
        'exec 9>/var/lock/bukae-deploy.lock',
        'flock -w 30 9',
        'trap cleanup_smoke_source_sync EXIT',
        'flock -u 9 || true',
        'exec 9>&- || true',
    )
    missing = [value for value in required if value not in builder_text]
    if missing:
        raise SystemExit("missing deployment lock contract: " + ", ".join(missing))

    positions = {value: builder_text.index(value) for value in required}
    first_mutation = builder_text.index("sudo docker stop bukae-api-server")
    if any(position > first_mutation for position in positions.values()):
        raise SystemExit("deployment lock must be acquired before container mutation")

    if 'PARAMETERS_JSON="$(scripts/build_api_ssm_parameters.sh)"' not in workflow_text:
        raise SystemExit("workflow does not build the locked SSM command from the parameter builder")

    if "deploy-api-main" not in workflow_text:
        raise SystemExit("workflow concurrency group is missing")

    print("deployment lock contract: PASS")


if __name__ == "__main__":
    main()
