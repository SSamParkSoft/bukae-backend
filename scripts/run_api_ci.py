#!/usr/bin/env python3
"""Select audited PR test scopes; uncertainty always runs the full suite."""

import argparse
import fnmatch
import os
import re
import shlex
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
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
    MAIN + 'dto/request/CreateReferenceAnalysisRequest.java',
    MAIN + 'controller/ReferenceIdeationController.java',
    MAIN + 'controller/ReferenceIntelligenceController.java',
    MAIN + 'entity/CommonReferenceAnalysis.java',
    MAIN + 'service/CommonReferenceAnalysisService.java',
    MAIN + 'service/CommonReferenceAnalysisDispatchService.java',
    MAIN + 'service/ReferenceIntelligenceService.java',
    MAIN + 'service/ReferenceArtifactUnlockService.java',
}


# Explicit audited inventory, not security/** or config/** allowlists. These
# test files/transport context do not exercise DB state. Runtime OAuth/storage
# sources below also select native SAS + real PostgreSQL consumers.
MCP_READ_CONSUMERS = (
    'com.java.bukae.project.service.ReferenceIntelligenceServiceTest',
    'com.java.bukae.project.service.ReferencePlanningGuideServiceTest',
    'com.java.bukae.project.controller.ReferenceIntelligenceControllerTest',
    'com.java.bukae.project.ideation.ReferenceIdeationServiceTest',
    'com.java.bukae.project.dto.response.ReferenceAnalysisResponseV2Test',
)
MCP_TESTS = (
    'com.java.bukae.config.McpConfigTest',
    'com.java.bukae.config.McpSecurityIntegrationTest',
    'com.java.bukae.config.McpResourceSecurityIntegrationTest',
    'com.java.bukae.config.McpIdeationReadPausedIntegrationTest',
    'com.java.bukae.config.McpRequestLimitFilterTest',
    'com.java.bukae.config.McpPreauthenticationLimitIntegrationTest',
    'com.java.bukae.security.mcp.McpBrowserFlowTest',
    'com.java.bukae.user.controller.McpConnectionControllerTest',
    'com.java.bukae.project.mcp.McpProtocolTest',
    'com.java.bukae.project.mcp.ReferenceReadToolsTest',
    'com.java.bukae.project.mcp.ReferenceAnalysisCreateToolsTest',
    'com.java.bukae.security.mcp.McpRequestPrincipalTest',
    'com.java.bukae.security.mcp.McpOAuthRequestPolicyTest',
    'com.java.bukae.security.mcp.McpCredentialCipherTest',
    'com.java.bukae.security.mcp.McpClientProvisionerTest',
    'com.java.bukae.config.McpDynamicRegistrationConfigTest',
    'com.java.bukae.security.mcp.McpDcrRegistrationTest',
    'com.java.bukae.security.mcp.McpCredentialCleanupSchedulerTest',
    *MCP_READ_CONSUMERS,
)
# Gradle selects test classes; a package-private sibling can live in another
# class's Java source. Source validation and path selection use the same owner.
TEST_SOURCE_OWNERS = {
    'com.java.bukae.config.McpIdeationReadPausedIntegrationTest':
        'com.java.bukae.config.McpResourceSecurityIntegrationTest',
}
MCP_FILES = {
    'api-server/src/main/java/com/java/bukae/config/McpConfig.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpRequestPrincipal.java',
    MAIN + 'mcp/ReferenceAnalysisTools.java',
    MAIN + 'mcp/ReferenceIdeationTools.java',
    MAIN + 'mcp/McpReadToolSupport.java',
    MAIN + 'mcp/McpToolSupport.java',
    MAIN + 'mcp/ReferenceAnalysisCreateTools.java',
    MAIN + 'mcp/ReferencePlanningTools.java',
    # The shared text/service is read-only; its HTTP controller and service
    # consumers stay in MCP_READ_CONSUMERS so template-only edits keep both paths.
    MAIN + 'service/ReferencePlanningGuideService.java',
    MAIN + 'dto/response/ReferencePlanningGuideResponse.java',
    'api-server/src/main/resources/prompts/reference-analysis-planning-guide.v1.md',
    MAIN + 'mcp/McpReadLimits.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpRequestLimitFilter.java',
    # Existing service test edits retain their broader project scope. They are
    # consumers of MCP read adapters, not MCP-exclusive source files.
    *('api-server/src/test/java/' + TEST_SOURCE_OWNERS.get(name, name).replace('.', '/') + '.java'
      for name in MCP_TESTS if name not in MCP_READ_CONSUMERS),
}

# Persistence tests use the existing postgresTest task, never the regular task.
MCP_POSTGRES_TESTS = (
    'com.java.bukae.security.mcp.McpAuthorizationPersistencePostgresTest',
    'com.java.bukae.security.mcp.McpGrantLifecyclePostgresTest',
    'com.java.bukae.security.mcp.McpDcrRegistrationPostgresTest',
)
# Request policy performs authorization-store lookups; provisioner's CLI writes
# clients. Their pure harness edits can skip DB, but runtime edits cannot.
MCP_POSTGRES_FILES = {
    # New registrations and public-client grants share the persisted OAuth boundary.
    'api-server/src/main/java/com/java/bukae/config/McpDynamicRegistrationConfig.java',
    *('api-server/src/main/java/com/java/bukae/security/mcp/' + name + '.java' for name in (
        'McpClientPolicy', 'McpScopePolicy', 'McpDcrController', 'McpDcrFilter', 'McpDcrRequest',
        'McpDcrService', 'McpDcrRedirectPolicy',
        'McpPublicClientAuthentication', 'McpRefreshTokenGenerator',
    )),

    'api-server/src/main/java/com/java/bukae/security/mcp/McpCredentialCleanupService.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpCredentialCleanupScheduler.java',
    'api-server/src/main/java/com/java/bukae/config/McpResourceSecurityConfig.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpResourceAuthenticationConverter.java',
    'api-server/src/main/java/com/java/bukae/user/controller/McpConnectionController.java',
    'api-server/src/main/java/com/java/bukae/user/dto/auth/McpConnectionsResponse.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpOAuthRequestPolicy.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpClientProvisioner.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpAuthorizationService.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpGrantAuthenticationProvider.java',
    'api-server/src/main/java/com/java/bukae/user/service/auth/McpConnectionService.java',
    'api-server/src/main/java/com/java/bukae/user/entity/auth/McpConnection.java',
    'api-server/src/main/java/com/java/bukae/user/repository/auth/McpConnectionRepository.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpCredentialCipher.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/EncryptedMcpAuthorizationService.java',
    *('api-server/src/test/java/' + name.replace('.', '/') + '.java' for name in MCP_POSTGRES_TESTS),
}

# Browser callbacks call this flow through existing Google handlers/repository.
# Keep those consumers without allowlisting edits to the shared Google boundary.
MCP_BROWSER_CONSUMERS = (
    # A rendered consent form must survive its browser's subsequent asset requests.
    'com.java.bukae.security.mcp.McpConsentMvcTest',
    'com.java.bukae.security.mcp.McpConsentRenderingTest',
    'com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandlerTest',
    'com.java.bukae.security.handler.OAuth2AuthenticationFailureHandlerTest',
    'com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepositoryTest',
)
MCP_BROWSER_FILES = {
    'api-server/src/main/java/com/java/bukae/config/McpBrowserSecurityConfig.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpBrowserFlowService.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpBrowserAuthenticationFilter.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpExplicitConsentService.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpConsentController.java',
    'api-server/src/main/java/com/java/bukae/security/mcp/McpAuthorizationResponseHandler.java',
    'api-server/src/main/resources/templates/mcp/consent.html',
}


def needs_postgres(scope: str) -> bool:
    return bool({'mcp-db', 'mcp-browser'} & set(scope.split('+')))


def select_scope(paths: list[str]) -> tuple[str, list[str]]:
    scopes = set()
    unknown = []
    reasons = []
    for path in paths:
        if path in MCP_BROWSER_FILES:
            scopes.add('mcp-browser')
        elif path in MCP_POSTGRES_FILES:
            scopes.add('mcp-db')
        elif path in MCP_FILES:
            scopes.add('mcp')
        elif (path in PROJECT_FILES or path.startswith(PROJECT_PREFIXES)
                or (path.startswith(TEST) and path.endswith('Test.java'))):
            scopes.add('project')
        elif path.startswith('docs/') and path.endswith('.md'):
            continue
        else:
            unknown.append(path)
    if unknown:
        return 'full', ['Unmapped/shared changes:'] + unknown
    if not scopes:
        return 'full', ['No audited test scope detected.']
    if 'project' in scopes:
        reasons.append('Dedicated project boundary: project unit + PostgreSQL regressions; '
                       'McpProtocolTest consumes shared request/response schemas and public fixtures.')
    if 'mcp-browser' in scopes:
        scopes.discard('mcp-db')
        scopes.discard('mcp')
        reasons.append('MCP browser runtime: PostgreSQL + Google callback/cookie consumer regressions.')
    if 'mcp-db' in scopes:
        scopes.discard('mcp')
        reasons.append('MCP persistence boundary: dedicated PostgreSQL regression required.')
    if any(part.startswith('mcp') for part in scopes):
        reasons.append('Explicit MCP inventory: dedicated transport/security/schema harnesses.')
    return '+'.join(sorted(scopes, reverse=True)), reasons


def test_filters(scope: str) -> dict[str, tuple[str, ...]]:
    if scope == 'full':
        return {'test': (), 'postgresTest': ()}
    patterns = []
    if 'project' in scope.split('+'):
        patterns.append('com.java.bukae.project.*')
        # Project DTO/service changes also affect the authenticated Servlet
        # adapter. Its test lives outside project.*, so retain it explicitly.
        patterns.append('com.java.bukae.config.McpResourceSecurityIntegrationTest')
    if 'mcp' in scope:
        patterns.extend(name for name in MCP_TESTS
                        if not any(fnmatch.fnmatchcase(name, pattern) for pattern in patterns))
    if 'mcp-browser' in scope.split('+'):
        patterns.extend(MCP_BROWSER_CONSUMERS)
    postgres = []
    if 'project' in scope.split('+'):
        postgres.append('com.java.bukae.project.*')
    if needs_postgres(scope):
        postgres.extend(MCP_POSTGRES_TESTS)
    # PostgreSQL is omitted only for the audited persistence-free MCP inventory.
    return {'test': tuple(patterns), **({'postgresTest': tuple(postgres)} if postgres else {})}


def expected_tests(scope: str) -> tuple[str, ...]:
    if scope == 'full':
        return ()
    expected = list(MCP_TESTS) if 'mcp' in scope else [
        'com.java.bukae.project.mcp.McpProtocolTest',
        'com.java.bukae.project.mcp.ReferenceReadToolsTest',
        'com.java.bukae.config.McpResourceSecurityIntegrationTest',
    ]
    if needs_postgres(scope):
        expected.extend(MCP_POSTGRES_TESTS)
    if 'mcp-browser' in scope.split('+'):
        expected.extend(MCP_BROWSER_CONSUMERS)
    return tuple(expected)


def validate_manifest(repo: Path, scope: str) -> None:
    for name in expected_tests(scope):
        source_owner = TEST_SOURCE_OWNERS.get(name, name)
        path = repo / 'api-server/src/test/java' / (source_owner.replace('.', '/') + '.java')
        if not path.is_file():
            raise ValueError(f'Expected CI test source missing: {name} ({path})')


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
    for task, patterns in test_filters(scope).items():
        command.append(task)
        for pattern in patterns:
            command.extend(['--tests', pattern])
    return command + ['bootJar']


def test_results(repo: Path, scope: str) -> list[str]:
    lines = []
    seen = set()
    for task in test_filters(scope):
        suites = [ET.parse(path).getroot() for path in
                  (repo / 'api-server/build/test-results' / task).glob('TEST-*.xml')]
        # Gradle leaves old filtered reports in some cache states: count only
        # this selection, and retain cached reports for UP-TO-DATE task output.
        patterns = test_filters(scope)[task]
        suites = [suite for suite in suites if not patterns or
                  any(fnmatch.fnmatchcase(suite.get('name', ''), p) for p in patterns)]
        seen.update(suite.get('name') for suite in suites if int(suite.get('tests', '0')) > 0)
        lines.append(f'{task} classes: ' + ', '.join(sorted(suite.get('name', '') for suite in suites)))
        count = sum(int(suite.get('tests', '0')) for suite in suites)
        skipped = sum(int(suite.get('skipped', '0')) for suite in suites)
        seconds = sum(float(suite.get('time', '0')) for suite in suites)
        lines.append(f'{task}: tests={count}, skipped={skipped}, reported test time={seconds:.3f}s '
                     '(XML, may be cached; see Gradle task outcome)')
    missing = set(expected_tests(scope)) - seen
    if missing:
        raise ValueError('Expected CI test results missing: ' + ', '.join(sorted(missing)))
    return lines


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--full', action='store_true', help='Force all tests (also the manual CI default).')
    parser.add_argument('--dry-run', action='store_true', help='Print selection without running Gradle.')
    args = parser.parse_args(argv)
    selection_started = time.monotonic()
    scope, reasons = (('full', ['Explicit full suite.']) if args.full else
                      selection(ROOT, os.environ.get('CI_BASE_SHA', ''), os.environ.get('CI_HEAD_SHA', '')))
    selection_timing = f'Change detection/selection: {time.monotonic() - selection_started:.3f}s'
    command = gradle_command(scope)
    print(f'API CI scope: {scope}', flush=True)
    print(selection_timing, flush=True)
    for reason in reasons:
        print(reason, flush=True)
    print(f'Command: {shlex.join(command)}', flush=True)
    if args.dry_run:
        return 0
    try:
        validate_manifest(ROOT, scope)
    except ValueError as error:
        print(str(error), flush=True)
        return 1
    started = time.monotonic()
    # One invocation; normal Gradle no-match failure retained for each task.
    # Native task hooks observe this same build, including compile and bootJar;
    # they do not create an additional runner or execute tests twice.
    with tempfile.TemporaryDirectory(prefix='bukae-api-ci-') as directory:
        timing_file = Path(directory) / 'task-times.txt'
        init_file = Path(directory) / 'timing.gradle'
        init_file.write_text("""
import java.util.concurrent.ConcurrentHashMap

def started = new ConcurrentHashMap<String, Long>()
def timingFile = new File(INJECT_TIMING_PATH)
gradle.taskGraph.beforeTask { task -> started.put(task.path, System.nanoTime()) }
gradle.taskGraph.afterTask { task, state ->
    def begin = started.remove(task.path)
    def elapsed = begin == null ? 0 : (System.nanoTime() - begin) / 1000000000.0
    def outcome = state.failure ? 'FAILED' : (state.skipMessage ?: 'EXECUTED')
    synchronized(timingFile) {
        timingFile.append("${task.path}: ${outcome}, ${elapsed}s\\n")
    }
}
""".replace('INJECT_TIMING_PATH', "'" + str(timing_file).replace("'", "\\'") + "'"))
        result = subprocess.run(command + ['--init-script', str(init_file)],
                                cwd=ROOT / 'api-server').returncode
        lines = [selection_timing, f'Gradle wall time: {time.monotonic() - started:.3f}s']
        if timing_file.exists():
            lines.extend(timing_file.read_text().splitlines())
    if result == 0:
        try:
            lines.extend(test_results(ROOT, scope))
        except (ValueError, ET.ParseError) as error:
            lines.append(str(error))
            result = 1
    for line in lines[1:]:
        print(line, flush=True)
    summary = os.environ.get('GITHUB_STEP_SUMMARY')
    if summary:
        with open(summary, 'a') as output:
            output.write('\nAPI CI scope: ' + scope + '\n\n')
            output.write('\n'.join('- ' + line for line in reasons +
                                   [f'Command: `{shlex.join(command)}`'] + lines) + '\n')
    return result


if __name__ == '__main__':
    raise SystemExit(main())
