#!/usr/bin/env python3
"""Fail closed if the API SSM deployment does not hold the shared host lock."""

from pathlib import Path


WORKFLOW = Path(__file__).parents[1] / ".github/workflows/deploy-api.yml"


def main() -> None:
    text = WORKFLOW.read_text(encoding="utf-8")
    required = (
        'exec 9>/var/lock/bukae-deploy.lock',
        'flock -w 30 9',
        "trap 'flock -u 9 || true; exec 9>&- || true' EXIT",
    )
    missing = [value for value in required if value not in text]
    if missing:
        raise SystemExit("missing deployment lock contract: " + ", ".join(missing))

    positions = {value: text.index(value) for value in required}
    first_mutation = text.index("sudo docker stop bukae-api-server")
    if any(position > first_mutation for position in positions.values()):
        raise SystemExit("deployment lock must be acquired before container mutation")

    if "deploy-api-main" not in text:
        raise SystemExit("workflow concurrency group is missing")

    print("deployment lock contract: PASS")


if __name__ == "__main__":
    main()
