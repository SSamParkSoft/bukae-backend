#!/usr/bin/env python3
"""Regression checks for CI selection; no Java/Docker prerequisites."""

import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import run_api_ci as ci


class ApiCiSelectionTest(unittest.TestCase):
    def test_shared_planning_guide_keeps_http_and_mcp_consumers(self):
        paths = [
            ci.MAIN + 'mcp/ReferencePlanningTools.java',
            ci.MAIN + 'service/ReferencePlanningGuideService.java',
            ci.MAIN + 'dto/response/ReferencePlanningGuideResponse.java',
            'api-server/src/main/resources/prompts/reference-analysis-planning-guide.v1.md',
        ]
        for path in paths:
            with self.subTest(path=path):
                scope, _ = ci.select_scope([path])
                self.assertEqual(scope, 'mcp')
                filters = ci.test_filters(scope)['test']
                self.assertIn('com.java.bukae.project.mcp.ReferenceReadToolsTest', filters)
                self.assertIn('com.java.bukae.project.service.ReferencePlanningGuideServiceTest', filters)
                self.assertIn('com.java.bukae.project.controller.ReferenceIntelligenceControllerTest', filters)

    def test_dedicated_ideation_selects_project_regressions(self):
        scope, _ = ci.select_scope([
            ci.MAIN + 'ideation/ReferenceIdeationService.java',
            ci.MAIN + 'controller/ReferenceIdeationController.java',
            'docs/api/reference-ideation-artifact-unlock.md',
        ])
        self.assertEqual(scope, 'project')

    def test_project_test_or_contract_change_selects_project(self):
        for path in [ci.TEST + 'ideation/ReferenceIdeationBundleTest.java',
                     ci.PUBLIC_BUNDLE + 'schemas/response.schema.json']:
            with self.subTest(path=path):
                self.assertEqual(ci.select_scope([path])[0], 'project')

    def test_mcp_dedicated_tests_select_explicit_scope_without_database_task(self):
        for path in ci.MCP_FILES:
            with self.subTest(path=path):
                self.assertEqual(ci.select_scope([path])[0], 'mcp')
        command = ci.gradle_command('mcp')
        self.assertNotIn('postgresTest', command)
        self.assertIn('com.java.bukae.config.McpConfigTest', command)
        self.assertIn('com.java.bukae.config.McpIdeationReadPausedIntegrationTest', command)
        self.assertNotIn('api-server/src/test/java/com/java/bukae/config/McpIdeationReadPausedIntegrationTest.java',
                         ci.MCP_FILES)
        self.assertIn('com.java.bukae.project.mcp.McpProtocolTest', command)
        self.assertEqual(command[-1], 'bootJar')

    def test_mcp_limits_select_the_real_preauth_and_read_consumers(self):
        for suffix in ['project/mcp/McpReadLimits.java',
                       'security/mcp/McpRequestLimitFilter.java']:
            with self.subTest(suffix=suffix):
                scope, _ = ci.select_scope(['api-server/src/main/java/com/java/bukae/' + suffix])
                self.assertEqual(scope, 'mcp')
                command = ci.gradle_command(scope)
                self.assertIn('com.java.bukae.config.McpPreauthenticationLimitIntegrationTest', command)
                self.assertIn('com.java.bukae.config.McpRequestLimitFilterTest', command)
                self.assertIn('com.java.bukae.project.mcp.ReferenceReadToolsTest', command)
                self.assertNotIn('postgresTest', command)
        self.assertEqual(ci.select_scope([
            'api-server/src/main/java/com/java/bukae/config/McpResourceSecurityConfig.java'])[0], 'mcp-db')

    def test_dcr_changes_keep_registration_and_grant_database_regressions(self):
        for path in [
            'config/McpDynamicRegistrationConfig.java',
            'security/mcp/McpDcrController.java',
            'security/mcp/McpDcrService.java',
            'security/mcp/McpClientPolicy.java',
        ]:
            scope, _ = ci.select_scope(['api-server/src/main/java/com/java/bukae/' + path])
            self.assertEqual(scope, 'mcp-db')
            filters = ci.test_filters(scope)
            self.assertIn('com.java.bukae.security.mcp.McpDcrRegistrationTest', filters['test'])
            self.assertIn('com.java.bukae.security.mcp.McpDcrRegistrationPostgresTest', filters['postgresTest'])
            self.assertIn('com.java.bukae.security.mcp.McpGrantLifecyclePostgresTest', filters['postgresTest'])
        # Shared OAuth/security configuration still requires the full suite.
        self.assertEqual(ci.select_scope([
            'api-server/src/main/java/com/java/bukae/config/McpAuthorizationServerConfig.java'])[0], 'full')

    def test_browser_runtime_includes_google_consumers_and_postgres(self):
        for path in ci.MCP_BROWSER_FILES:
            with self.subTest(path=path):
                scope, _ = ci.select_scope([path])
                self.assertEqual(scope, 'mcp-browser')
                filters = ci.test_filters(scope)
                self.assertEqual(filters['postgresTest'], ci.MCP_POSTGRES_TESTS)
                for consumer in ci.MCP_BROWSER_CONSUMERS:
                    self.assertIn(consumer, filters['test'])
        scope, _ = ci.select_scope([
            next(iter(ci.MCP_BROWSER_FILES)), next(iter(ci.MCP_POSTGRES_FILES)),
            ci.MAIN + 'ideation/ReferenceIdeationResponse.java',
        ])
        self.assertEqual(scope, 'project+mcp-browser')
        for patterns in ci.test_filters(scope).values():
            self.assertEqual(len(patterns), len(set(patterns)))
        for consumer in ci.MCP_BROWSER_CONSUMERS:
            path = 'api-server/src/test/java/' + consumer.replace('.', '/') + '.java'
            self.assertEqual(ci.select_scope([path])[0], 'full')

    def test_browser_filter_and_template_keep_rendered_form_regressions(self):
        for path in [
            'api-server/src/main/java/com/java/bukae/security/mcp/McpBrowserAuthenticationFilter.java',
            'api-server/src/main/resources/templates/mcp/consent.html',
        ]:
            with self.subTest(path=path):
                scope, _ = ci.select_scope([path])
                for test in ['McpConsentMvcTest', 'McpConsentRenderingTest']:
                    self.assertIn('com.java.bukae.security.mcp.' + test,
                                  ci.test_filters(scope)['test'])

    def test_d_e_runtime_selects_database_but_test_edits_do_not(self):
        prefix = 'api-server/src/main/java/com/java/bukae/'
        for suffix in ['config/McpResourceSecurityConfig.java',
                       'security/mcp/McpResourceAuthenticationConverter.java',
                       'user/controller/McpConnectionController.java',
                       'user/dto/auth/McpConnectionsResponse.java']:
            self.assertEqual(ci.select_scope([prefix + suffix])[0], 'mcp-db')
        for name in ['com.java.bukae.config.McpResourceSecurityIntegrationTest',
                     'com.java.bukae.security.mcp.McpBrowserFlowTest',
                     'com.java.bukae.user.controller.McpConnectionControllerTest']:
            self.assertIn(name, ci.test_filters('mcp')['test'])
            self.assertEqual(ci.select_scope([
                'api-server/src/test/java/' + name.replace('.', '/') + '.java'])[0], 'mcp')

    def test_a_b_runtime_sources_include_native_sas_database_consumer(self):
        prefix = 'api-server/src/main/java/com/java/bukae/'
        for suffix in [
            'security/mcp/McpCredentialCleanupService.java',
            'security/mcp/McpCredentialCleanupScheduler.java',
            'security/mcp/McpOAuthRequestPolicy.java',
            'security/mcp/McpClientProvisioner.java',
            'security/mcp/McpAuthorizationService.java',
            'security/mcp/McpGrantAuthenticationProvider.java',
            'user/service/auth/McpConnectionService.java',
            'user/entity/auth/McpConnection.java',
            'user/repository/auth/McpConnectionRepository.java',
        ]:
            with self.subTest(path=suffix):
                scope, _ = ci.select_scope([prefix + suffix])
                self.assertEqual(scope, 'mcp-db')
                self.assertIn('com.java.bukae.security.mcp.McpGrantLifecyclePostgresTest',
                              ci.test_filters(scope)['postgresTest'])
                self.assertIn('com.java.bukae.security.mcp.McpOAuthRequestPolicyTest',
                              ci.test_filters(scope)['test'])

    def test_new_dedicated_config_and_shared_user_security_changes_remain_full(self):
        prefix = 'api-server/src/main/java/com/java/bukae/'
        for suffix in [
            'config/McpAuthorizationServerConfig.java',
            'config/McpAuthorizationPersistenceConfig.java',
            'security/mcp/UnknownAuthenticationFilter.java',
            'user/service/account/AccountLifecycleFence.java',
            'user/repository/account/UserRepository.java',
        ]:
            with self.subTest(path=suffix):
                self.assertEqual(ci.select_scope([prefix + suffix])[0], 'full')

    def test_mcp_persistence_scope_keeps_tag_separation_and_unions_project(self):
        with patch.object(ci, 'MCP_POSTGRES_FILES', {'dedicated-persistence.java'}):
            scope, _ = ci.select_scope(['dedicated-persistence.java'])
            self.assertEqual(scope, 'mcp-db')
            self.assertEqual(ci.test_filters(scope)['postgresTest'], ci.MCP_POSTGRES_TESTS)
            command = ci.gradle_command(scope)
            self.assertEqual(command.count('test'), 1)
            self.assertEqual(command.count('postgresTest'), 1)
            self.assertEqual(command.count('bootJar'), 1)
            scope, _ = ci.select_scope(['dedicated-persistence.java', ci.MAIN + 'ideation/X.java'])
            filters = ci.test_filters(scope)
            self.assertEqual(scope, 'project+mcp-db')
            self.assertEqual(filters['postgresTest'],
                             ('com.java.bukae.project.*',) + ci.MCP_POSTGRES_TESTS)
            self.assertNotIn(ci.MCP_POSTGRES_TESTS[0], filters['test'])

    def test_mixed_scopes_union_without_overlapping_project_class_filters(self):
        scope, _ = ci.select_scope([
            ci.MAIN + 'ideation/ReferenceIdeationResponse.java',
            'api-server/src/test/java/com/java/bukae/config/McpConfigTest.java',
        ])
        self.assertEqual(scope, 'project+mcp')
        filters = ci.test_filters(scope)
        self.assertIn('com.java.bukae.project.*', filters['test'])
        self.assertIn('com.java.bukae.config.McpConfigTest', filters['test'])
        self.assertNotIn('com.java.bukae.project.mcp.McpProtocolTest', filters['test'])
        for patterns in filters.values():
            self.assertEqual(len(patterns), len(set(patterns)))

    def test_existing_schema_input_selects_project_and_mcp_consumer(self):
        scope, reasons = ci.select_scope([ci.MAIN + 'dto/request/CreateReferenceAnalysisRequest.java'])
        self.assertEqual(scope, 'project')
        self.assertTrue(any('McpProtocolTest' in reason for reason in reasons))
        self.assertIn('com.java.bukae.config.McpResourceSecurityIntegrationTest',
                      ci.test_filters(scope)['test'])

    def test_read_adapters_include_actual_service_and_public_response_consumers(self):
        for name in ('ReferenceAnalysisTools', 'ReferenceIdeationTools', 'McpReadToolSupport'):
            scope, _ = ci.select_scope([ci.MAIN + 'mcp/' + name + '.java'])
            self.assertEqual(scope, 'mcp')
            self.assertNotIn('postgresTest', ci.test_filters(scope))
            for consumer in ('com.java.bukae.project.mcp.ReferenceReadToolsTest',
                             'com.java.bukae.project.service.ReferenceIntelligenceServiceTest',
                             'com.java.bukae.project.ideation.ReferenceIdeationServiceTest',
                             'com.java.bukae.project.dto.response.ReferenceAnalysisResponseV2Test'):
                self.assertIn(consumer, ci.test_filters(scope)['test'])
                self.assertIn(consumer, ci.expected_tests(scope))
        self.assertEqual(ci.select_scope([ci.MAIN + 'mcp/UnknownWriteTool.java'])[0], 'full')

    def test_create_adapter_and_scope_policy_keep_their_consumers(self):
        for name in ('ReferenceAnalysisCreateTools', 'McpToolSupport'):
            scope, _ = ci.select_scope([ci.MAIN + 'mcp/' + name + '.java'])
            self.assertEqual(scope, 'mcp')
            self.assertIn('com.java.bukae.project.mcp.ReferenceAnalysisCreateToolsTest',
                          ci.test_filters(scope)['test'])
            self.assertIn('com.java.bukae.project.mcp.ReferenceReadToolsTest',
                          ci.test_filters(scope)['test'])
        scope, _ = ci.select_scope([
            'api-server/src/main/java/com/java/bukae/security/mcp/McpScopePolicy.java'])
        self.assertEqual(scope, 'mcp-db')
        self.assertIn('com.java.bukae.security.mcp.McpGrantLifecyclePostgresTest',
                      ci.test_filters(scope)['postgresTest'])

    def test_missing_expected_test_fails_before_gradle(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaisesRegex(ValueError, 'Expected CI test source missing'):
                ci.validate_manifest(Path(directory), 'mcp')

    def test_shared_unknown_and_build_changes_force_full(self):
        for path in [ci.MAIN + 'entity/Project.java',
                     'api-server/src/main/java/com/java/bukae/exception/ErrorCode.java',
                     'api-server/src/main/resources/application.yml',
                     'api-server/src/test/resources/application-test.yml',
                     'api-server/build.gradle', '.github/workflows/ci-api.yml',
                     'api-server/src/main/java/com/java/bukae/config/SecurityConfig.java',
                     'api-server/src/main/java/com/java/bukae/security/handler/OAuth2AuthenticationSuccessHandler.java',
                     'scripts/run_api_ci.py', 'scripts/test_run_api_ci.py',
                     'ops/database/new-migration.sql',
                     'api-server/src/main/java/com/java/bukae/user/service/UserService.java',
                     'unknown/file.java']:
            with self.subTest(path=path):
                self.assertEqual(ci.select_scope([ci.MAIN + 'ideation/X.java', path])[0], 'full')

    def test_empty_and_docs_only_do_not_silently_skip_tests(self):
        for paths in [[], ['docs/quality/test-structure.md']]:
            self.assertEqual(ci.select_scope(paths)[0], 'full')

    def test_filters_apply_to_both_tasks_and_build_remains(self):
        self.assertEqual(ci.gradle_command('project'), [
            './gradlew', '--no-daemon', 'test', '--tests', 'com.java.bukae.project.*',
            '--tests', 'com.java.bukae.config.McpResourceSecurityIntegrationTest',
            'postgresTest', '--tests', 'com.java.bukae.project.*', 'bootJar',
        ])
        self.assertEqual(ci.gradle_command('full'),
                         ['./gradlew', '--no-daemon', 'test', 'postgresTest', 'bootJar'])

    def test_expected_result_missing_or_empty_fails_even_when_other_classes_match(self):
        with tempfile.TemporaryDirectory() as directory:
            repo = Path(directory)
            result = repo / 'api-server/build/test-results/test'
            result.mkdir(parents=True)
            for name in ci.MCP_TESTS[:-1]:
                (result / f'TEST-{name}.xml').write_text(
                    f'<testsuite name="{name}" tests="1" skipped="0" time="0.1"/>')
            with self.assertRaisesRegex(ValueError, 'Expected CI test results missing'):
                ci.test_results(repo, 'mcp')
            name = ci.MCP_TESTS[-1]
            (result / f'TEST-{name}.xml').write_text(
                f'<testsuite name="{name}" tests="0" skipped="0" time="0"/>')
            with self.assertRaisesRegex(ValueError, 'Expected CI test results missing'):
                ci.test_results(repo, 'mcp')

    def test_real_repository_manifests_resolve_shared_source_test_classes(self):
        for scope in ('mcp', 'mcp-db', 'mcp-browser', 'project+mcp', 'project+mcp-browser'):
            with self.subTest(scope=scope):
                ci.validate_manifest(ci.ROOT, scope)

    def test_mcp_results_report_counts_and_class_names(self):
        with tempfile.TemporaryDirectory() as directory:
            repo = Path(directory)
            result = repo / 'api-server/build/test-results/test'
            result.mkdir(parents=True)
            for name in ci.MCP_TESTS:
                (result / f'TEST-{name}.xml').write_text(
                    f'<testsuite name="{name}" tests="2" skipped="1" time="0.2"/>')
            lines = ci.test_results(repo, 'mcp')
            self.assertTrue(any(f'tests={len(ci.MCP_TESTS) * 2}' in line for line in lines))
            self.assertTrue(any('McpProtocolTest' in line for line in lines))

    def test_missing_or_invalid_diff_uses_full(self):
        with patch.object(ci, 'changed_files', side_effect=ValueError('bad SHA')):
            self.assertEqual(ci.selection(Path('.'), 'bad', 'bad')[0], 'full')
        with patch.object(ci, 'changed_files', side_effect=subprocess.CalledProcessError(1, 'git')):
            self.assertEqual(ci.selection(Path('.'), 'a' * 40, 'b' * 40)[0], 'full')

    def test_runner_invokes_gradle_once_and_propagates_failure(self):
        with patch.object(ci, 'selection', return_value=('project', ['selected'])):
            with patch.object(ci.subprocess, 'run') as run:
                run.return_value.returncode = 7
                self.assertEqual(ci.main([]), 7)
                self.assertEqual(run.call_count, 1)
                actual = run.call_args.args[0]
                self.assertEqual(actual[:-2], ci.gradle_command('project'))
                self.assertEqual(actual[-2], '--init-script')
                self.assertEqual(run.call_args.kwargs, {'cwd': ci.ROOT / 'api-server'})

    def test_dry_run_does_not_execute_gradle(self):
        with patch.object(ci.subprocess, 'run') as run:
            self.assertEqual(ci.main(['--full', '--dry-run']), 0)
            run.assert_not_called()

    def test_real_git_diff_includes_all_pr_commits_deletes_and_rename_sides(self):
        with tempfile.TemporaryDirectory() as directory:
            repo = Path(directory)

            def git(*args):
                return subprocess.check_output(['git', *args], cwd=repo, text=True).strip()

            git('init', '-q')
            git('config', 'user.name', 'CI test')
            git('config', 'user.email', 'ci-test@example.invalid')
            old = repo / 'shared.java'
            old.write_text('shared\n')
            git('add', '.')
            git('commit', '-qm', 'base')
            base = git('rev-parse', 'HEAD')
            git('checkout', '-qb', 'feature')
            new = repo / (ci.MAIN + 'ideation/Moved.java')
            new.parent.mkdir(parents=True)
            old.rename(new)
            git('add', '-A')
            git('commit', '-qm', 'rename')
            (repo / 'docs.md').write_text('second commit\n')
            git('add', '.')
            git('commit', '-qm', 'next')
            head = git('rev-parse', 'HEAD')
            git('checkout', '-q', '--detach', base)
            (repo / 'base-only.java').write_text('advanced base\n')
            git('add', '.')
            git('commit', '-qm', 'base advanced')
            advanced_base = git('rev-parse', 'HEAD')
            paths = ci.changed_files(repo, advanced_base, head)
            self.assertEqual(set(paths), {'shared.java', ci.MAIN + 'ideation/Moved.java', 'docs.md'})
            self.assertEqual(ci.select_scope(paths)[0], 'full')


if __name__ == '__main__':
    unittest.main()
