#!/usr/bin/env python3
"""Select audited PR test scopes; uncertainty always runs the full suite."""

import argparse
import os
import re
import shlex
import subprocess
from pathlib import Path


ROOT = Path(__file__).resolve().parent.parent
MAIN = 'api-server/src/main/java/com/java/bukae/project/'
TEST = 'api-server/src/test/java/com/java/bukae/project/'
PUBLIC_BUNDLE = 'api-server/src/test/resources/contracts/reference-ideation-public-v1/'
# These dedicated boundaries have only project-package consumers. Shared project
# infrastructure is deliberately NOT covered by a blanket project/** rule.
PROJECT_PREFIXES = (
    MAIN + 'ideation/',
    MAIN + 'workflow/reference/',
    MAIN + 'workflow/common/',
    PUBLIC_BUNDLE,
    'api-server/src/test/resources/contracts/reference-ideation-internal-v1/',
)
PROJECT_FILES = {
    MAIN + 'controller/ReferenceIdeationController.java',
    MAIN + 'controller/ReferenceIntelligenceController.java',
    MAIN + 'entity/CommonReferenceAnalysis.java',
    MAIN + 'service/CommonReferenceAnalysisService.java',
    MAIN + 'service/CommonReferenceAnalysisDispatchService.java',
    MAIN + 'service/ReferenceIntelligenceService.java',
    MAIN + 'service/ReferenceArtifactUnlockService.java',
}


def select_scope(paths: list[str]) -> tuple[str, list[str]]:
    selected = False
    unknown = []
    for path in paths:
        if (path in PROJECT_FILES or path.startswith(PROJECT_PREFIXES)
                or (path.startswith(TEST) and path.endswith('Test.java'))):
            selected = True
        elif path.startswith('docs/') and path.endswith('.md'):
            continue
        else:
            unknown.append(path)
    if unknown:
        return 'full', ['Unmapped/shared changes:'] + unknown
    if not selected:
        return 'full', ['No audited test scope detected.']
    return 'project', ['Dedicated reference/project-test changes: project unit + PostgreSQL regressions.']


def changed_files(repo: Path, base: str, head: str) -> list[str]:
    # Arguments come from GitHub event env, never shell interpolation. Require
    # SHAs so a branch name cannot accidentally become a git option.
    if not all(re.fullmatch(r'[0-9a-fA-F]{40}', sha) for sha in (base, head)):
        raise ValueError('Missing/invalid PR base or head SHA.')
    output = subprocess.check_output(
        ['git', 'diff', '--name-only', '-z', '--no-renames', f'{base}...{head}', '--'],
        cwd=repo,
    )
    # --no-renames retains both old and new paths; deleting/moving a shared file
    # into an allowlisted directory must still force the full suite.
    return [path.decode('utf-8', errors='surrogateescape') for path in output.split(b'\0') if path]


def selection(repo: Path, base: str, head: str) -> tuple[str, list[str]]:
    try:
        return select_scope(changed_files(repo, base, head))
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        return 'full', [f'Change detection unavailable; full suite: {error}']


def gradle_command(scope: str) -> list[str]:
    command = ['./gradlew', '--no-daemon']
    for task in ('test', 'postgresTest'):
        command.append(task)
        if scope == 'project':
            command.extend(['--tests', 'com.java.bukae.project.*'])
    return command + ['bootJar']


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--full', action='store_true', help='Force all tests (also the manual CI default).')
    parser.add_argument('--dry-run', action='store_true', help='Print selection without running Gradle.')
    args = parser.parse_args(argv)
    scope, reasons = (('full', ['Explicit full suite.']) if args.full else
                      selection(ROOT, os.environ.get('CI_BASE_SHA', ''), os.environ.get('CI_HEAD_SHA', '')))
    command = gradle_command(scope)
    print(f'API CI scope: {scope}', flush=True)
    for reason in reasons:
        print(reason, flush=True)
    print(f'Command: {shlex.join(command)}', flush=True)
    if args.dry_run:
        return 0
    # One invocation, both tasks, normal Gradle no-match failure retained.
    return subprocess.run(command, cwd=ROOT / 'api-server').returncode


if __name__ == '__main__':
    raise SystemExit(main())
