#!/usr/bin/env python3
"""Regression checks for CI selection; no Java/Docker prerequisites."""

import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import run_api_ci as ci


class ApiCiSelectionTest(unittest.TestCase):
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

    def test_shared_unknown_and_build_changes_force_full(self):
        for path in [ci.MAIN + 'entity/Project.java',
                     'api-server/src/main/java/com/java/bukae/exception/ErrorCode.java',
                     'api-server/src/main/resources/application.yml',
                     'api-server/src/test/resources/application-test.yml',
                     'api-server/build.gradle', '.github/workflows/ci-api.yml',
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
            'postgresTest', '--tests', 'com.java.bukae.project.*', 'bootJar',
        ])
        self.assertEqual(ci.gradle_command('full'),
                         ['./gradlew', '--no-daemon', 'test', 'postgresTest', 'bootJar'])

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
                run.assert_called_once_with(ci.gradle_command('project'), cwd=ci.ROOT / 'api-server')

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
