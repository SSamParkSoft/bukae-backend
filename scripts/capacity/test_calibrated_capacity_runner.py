import copy
import importlib.util
from pathlib import Path
import tempfile
import subprocess
import sys
from unittest.mock import patch
import contextlib
import io
import unittest

spec = importlib.util.spec_from_file_location('runner', Path(__file__).with_name('calibrated_capacity_runner.py'))
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)
RID = '00000000-0000-0000-0000-000000000001'
SID = '00000000-0000-0000-0000-000000000002'


def outcome(status=None, payload=None, valid=False, retry_after=None):
    return dict(status=status, payload=payload, valid=valid, error=None,
                latency_ms=1, retry_after=retry_after)


class Clock:
    def __init__(self):
        self.now = 0
        self.waits = []
        self.interrupt = False
    def monotonic(self):
        return self.now
    def wait(self, seconds):
        self.waits.append(seconds)
        self.now += seconds
        return self.interrupt


class Validator:
    def validate_result(self, *args):
        return 'fake-validated-digest'


class HistoryFixtureTests(unittest.TestCase):
    def history(self, count):
        return dict(items=[{} for _ in range(count)], page=0, size=20,
                    hasPrevious=False, hasNext=False)

    def test_current_slice_accepts_exact_owned_fixture_without_total(self):
        for count in (20, 0):
            with self.subTest(count=count):
                m.validate_history_fixture(self.history(count), count)

    def test_rejects_extra_visible_history_and_incorrect_fixture_count(self):
        for count in (20, 0):
            for changes in (dict(hasNext=True), dict(items=[{}] * (count + 1)),
                            dict(items=[{}] * max(0, count - 1)) if count else dict(items=None)):
                with self.subTest(count=count, changes=changes):
                    with self.assertRaisesRegex(ValueError, 'fixture count mismatch'):
                        m.validate_history_fixture(dict(self.history(count), **changes), count)

    def test_rejects_missing_or_invalid_slice_metadata(self):
        for field, invalid in (('page', 1), ('page', False), ('size', 10),
                               ('hasPrevious', True), ('hasNext', 0)):
            for missing in (False, True):
                payload = self.history(20)
                if missing:
                    payload.pop(field)
                else:
                    payload[field] = invalid
                with self.subTest(field=field, missing=missing):
                    with self.assertRaisesRegex(ValueError, 'fixture count mismatch'):
                        m.validate_history_fixture(payload, 20)


class AdmissionTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.clock = Clock()
        self.calls = []

    def runner(self, responses, **kwargs):
        request_seconds = kwargs.pop('request_seconds', 0)
        def fake_request(account, method, path, body, key):
            self.calls.append((method, path, copy.deepcopy(body), key))
            self.clock.now += request_seconds
            return responses.pop(0)
        return m.Runner([dict(kind='reference', platform='YT', userUuid=RID)],
                        Path(self.tmp.name) / 'private.json', object(), Validator(), object(),
                        request_fn=fake_request, clock_fn=self.clock.monotonic,
                        wait_fn=self.clock.wait, random_fn=lambda low, high: low, **kwargs)

    def accepted(self, state='COMPLETED'):
        return outcome(202, dict(referenceAnalysisId=RID, sourceId=SID, status=state,
                        sourceUrl=m.source_url('YT', 0)), True)

    def test_default_timeout_exactly_one_post_unknown_pending(self):
        runner = self.runner([outcome()])
        runner.workflow(0)
        self.assertEqual(len(self.calls), 1)
        self.assertEqual(runner.records[0]['status'], 'UNKNOWN_ADMISSION')
        self.assertEqual(runner.summary()['pending_or_unknown'], 1)
        self.assertFalse(runner.summary()['owned_api_business_terminal'])
        self.assertEqual(self.clock.waits, [])

    def test_invalid_admission_no_default_replay(self):
        runner = self.runner([outcome(202, {'status': 'COMPLETED'}, True)])
        runner.workflow(0)
        self.assertEqual(len(self.calls), 1)
        self.assertEqual(runner.records[0]['status'], 'UNKNOWN_ADMISSION')

    def test_opt_in_cap_stable_body_key_equal_jitter(self):
        runner = self.runner([outcome(), outcome(503), outcome(429)], mode='retry-resilience')
        runner.workflow(0)
        self.assertEqual(len(self.calls), 3)
        self.assertEqual(self.calls[0], self.calls[1])
        self.assertEqual(self.calls[1], self.calls[2])
        self.assertEqual(self.clock.waits, [15, 30])
        self.assertEqual(runner.summary()['admission_retry_count'], 2)
        self.assertEqual(runner.records[0]['status'], 'UNKNOWN_ADMISSION')

    def test_retry_after_cannot_exceed_deadline(self):
        runner = self.runner([outcome(503, retry_after='120')], mode='retry-resilience')
        runner.workflow(0)
        self.assertEqual(len(self.calls), 1)
        self.assertEqual(self.clock.waits, [])

    def test_stop_after_wait_no_extra_post(self):
        self.clock.interrupt = True
        runner = self.runner([outcome()], mode='retry-resilience')
        runner.workflow(0)
        self.assertEqual(len(self.calls), 1)
        self.assertEqual(runner.records[0]['status'], 'UNKNOWN_ADMISSION')

    def test_valid_business_rejection_stops(self):
        runner = self.runner([outcome(409, {'code': 'OWNERSHIP_MISMATCH'})], mode='retry-resilience')
        runner.workflow(0)
        self.assertEqual(runner.records[0]['status'], 'REJECTED')
        self.assertEqual(len(self.calls), 1)

    def test_invalid_4xx_unknown(self):
        runner = self.runner([outcome(400)])
        runner.workflow(0)
        self.assertEqual(runner.records[0]['status'], 'UNKNOWN_ADMISSION')

    def test_known_identity_polls_get_only_after_admission(self):
        runner = self.runner([self.accepted(), self.accepted()])
        runner.workflow(0)
        self.assertEqual([c[0] for c in self.calls], ['POST', 'GET'])
        self.assertEqual(runner.records[0]['status'], 'COMPLETED')

    def recover(self, responses):
        def fake_request(account, method, path, body, key):
            self.calls.append((method, path, copy.deepcopy(body), key))
            return responses.pop(0)
        return m.Runner([dict(kind='reference', platform='YT', userUuid=RID)],
                        Path(self.tmp.name) / 'private.json', object(), Validator(), object(),
                        mode='recovery', request_fn=fake_request, clock_fn=self.clock.monotonic,
                        wait_fn=self.clock.wait, random_fn=lambda low, high: low)

    def test_unknown_recovery_preserves_original_run_body_key_and_cap_across_runs(self):
        runner = self.runner([outcome()])
        runner.workflow(0)
        original = self.calls[0]
        recovered = self.recover([outcome(), outcome()])
        self.assertEqual(recovered.run_id, runner.run_id)
        recovered.workflow(0)
        self.assertEqual(self.calls, [original] * 3)
        again = self.recover([])
        again.workflow(0)
        self.assertEqual(len(self.calls), 3)
        self.assertEqual(again.records[0]['status'], 'UNKNOWN_ADMISSION')

    def test_known_id_recovery_get_only_and_no_new_submission(self):
        runner = self.runner([self.accepted('QUEUED'), outcome()])
        self.clock.interrupt = True
        runner.workflow(0)
        self.clock.interrupt = False
        recovered = self.recover([self.accepted()])
        recovered.workflow(0)
        self.assertEqual([c[0] for c in self.calls], ['POST', 'GET', 'GET'])
        self.assertEqual(recovered.records[0]['status'], 'COMPLETED')

    def test_recovery_rejects_wrong_cohort_and_public_journal(self):
        runner = self.runner([outcome()])
        runner.workflow(0)
        runner.update(0, userUuid=SID)
        with self.assertRaisesRegex(ValueError, 'account or key'):
            self.recover([])
        runner.update(0, userUuid=RID)
        runner.state_file.chmod(0o644)
        with self.assertRaisesRegex(ValueError, 'owner-only'):
            self.recover([])

    def test_deadline_wait_overshoot_never_posts(self):
        runner = self.runner([outcome()], mode='retry-resilience')
        def overshoot(seconds):
            self.clock.now += 120
            return False
        runner.wait = overshoot
        runner.workflow(0)
        self.assertEqual(len(self.calls), 1)

    def test_journal_is_private_and_contains_no_jwt(self):
        runner = self.runner([outcome()])
        runner.workflow(0)
        self.assertEqual(runner.state_file.stat().st_mode & 0o777, 0o600)
        self.assertNotIn('jwt', runner.state_file.read_text())

    def test_retry_after_honored_before_second_post(self):
        runner = self.runner([outcome(429, retry_after='40'), self.accepted(), self.accepted()],
                             mode='retry-resilience')
        runner.workflow(0)
        self.assertEqual(self.clock.waits, [40])
        self.assertEqual([c[0] for c in self.calls], ['POST', 'POST', 'GET'])

    def test_recovery_does_not_replay_payment(self):
        runner = self.runner([])
        runner.mode = 'recovery'
        runner.records[0]['status'] = 'UNKNOWN_PAYMENT'
        runner.payment(0)
        self.assertEqual(self.calls, [])
        self.assertEqual(runner.records[0]['status'], 'UNKNOWN_PAYMENT')

    def test_fake_payment_provider_adapter_no_network(self):
        runner = self.runner([outcome(201, {'checkoutSessionId': RID}, True)])
        runner.accounts[0]['kind'] = runner.records[0]['kind'] = 'payment'
        class FakeProvider:
            def run_payment(self, adapter, user, run_id):
                status, payload = adapter('POST', '/api/v1/user/billing/checkout-sessions',
                                           user=user, json={}, headers={})
                assert status == 201
                return dict(subscriptionId=SID, paymentTransactionId=RID,
                            checkoutSessionId=payload['checkoutSessionId'])
        runner.provider = FakeProvider()
        runner.payment(0)
        self.assertEqual(runner.records[0]['status'], 'PAID')
        self.assertEqual(len(self.calls), 1)

    def test_post_terminal_timeout_stop_recovery_requires_get_validation(self):
        runner = self.runner([self.accepted(), outcome()])
        self.clock.interrupt = True
        runner.workflow(0)
        self.assertFalse(runner.summary()['owned_api_business_terminal'])
        self.assertEqual(runner.summary()['completed'], 0)
        self.clock.interrupt = False
        recovered = self.recover([self.accepted()])
        recovered.workflow(0)
        self.assertEqual([c[0] for c in self.calls], ['POST', 'GET', 'GET'])
        self.assertTrue(recovered.records[0]['validatedResult'])
        self.assertTrue(recovered.summary()['owned_api_business_terminal'])

    def test_legacy_or_poll_crash_terminal_without_proof_requires_recovery_get(self):
        for state in ['COMPLETED', 'FAILED', 'EXPIRED']:
            with self.subTest(state=state):
                self.calls.clear()
                path = Path(self.tmp.name) / 'private.json'
                if path.exists():
                    path.unlink()
                runner = self.runner([self.accepted('QUEUED'), outcome()])
                self.clock.interrupt = True
                runner.workflow(0)
                runner.update(0, status=state)
                self.assertFalse(runner.summary()['owned_api_business_terminal'])
                self.clock.interrupt = False
                recovered = self.recover([self.accepted(state)])
                recovered.workflow(0)
                self.assertEqual(self.calls[-1][0], 'GET')
                self.assertTrue(recovered.summary()['owned_api_business_terminal'])
                self.assertEqual(recovered.records[0]['persistedTerminalStatus'], state)

    def test_terminal_get_before_stop_still_needs_completed_validation(self):
        runner = self.runner([self.accepted('QUEUED'), self.accepted()])
        original = runner.request_fn
        def stop_at_get(account, method, path, body, key):
            response = original(account, method, path, body, key)
            if method == 'GET':
                runner.stop.set()
            return response
        runner.request_fn = stop_at_get
        runner.workflow(0)
        self.assertFalse(runner.summary()['owned_api_business_terminal'])
        recovered = self.recover([self.accepted()])
        recovered.workflow(0)
        self.assertTrue(recovered.records[0]['validatedResult'])

    def test_lock_blocks_other_process_before_any_traffic_and_releases(self):
        path = Path(self.tmp.name) / 'private.json'
        code = """import importlib.util, pathlib, sys
spec = importlib.util.spec_from_file_location('runner', sys.argv[1])
m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
try:
    lock = m.JournalLock(sys.argv[2])
except Exception:
    sys.exit(2)
pathlib.Path(sys.argv[3]).write_text('traffic permitted')
lock.close()
"""
        sentinel = Path(self.tmp.name) / 'traffic'
        args = [sys.executable, '-c', code, str(Path(m.__file__)), str(path), str(sentinel)]
        lock = m.JournalLock(path)
        self.addCleanup(lock.close)
        child = subprocess.run(args, capture_output=True, timeout=5)
        self.assertEqual(child.returncode, 2)
        self.assertFalse(sentinel.exists())
        # Atomic journal replacement must not change the stable lock inode.
        path.write_text('{}')
        child = subprocess.run(args, capture_output=True, timeout=5)
        self.assertEqual(child.returncode, 2)
        lock.close()
        child = subprocess.run(args, capture_output=True, timeout=5)
        self.assertEqual(child.returncode, 0, child.stderr)
        self.assertTrue(sentinel.exists())

    def test_lock_file_private_and_no_symlink(self):
        path = Path(self.tmp.name) / 'private.json'
        lock_path = Path(str(path) + '.lock')
        lock = m.JournalLock(path)
        self.assertEqual(lock_path.stat().st_mode & 0o777, 0o600)
        lock.close()
        lock_path.chmod(0o644)
        with self.assertRaisesRegex(ValueError, 'owner-only'):
            m.JournalLock(path)
        lock_path.unlink()
        target = Path(self.tmp.name) / 'target'
        target.touch(mode=0o600)
        lock_path.symlink_to(target)
        with self.assertRaises(OSError):
            m.JournalLock(path)

    def test_poll_terminal_stop_window_recovery_validates_again(self):
        runner = self.runner([self.accepted('QUEUED'), self.accepted('QUEUED'), self.accepted()])
        original = runner.request_fn
        def stop_on_completed_get(account, method, path, body, key):
            response = original(account, method, path, body, key)
            if method == 'GET' and response['payload']['status'] == 'COMPLETED':
                runner.stop.set()
            return response
        runner.request_fn = stop_on_completed_get
        runner.workflow(0)
        self.assertEqual(runner.records[0]['persistedTerminalStatus'], 'COMPLETED')
        self.assertFalse(runner.summary()['owned_api_business_terminal'])
        recovered = self.recover([self.accepted()])
        recovered.workflow(0)
        self.assertEqual([c[0] for c in self.calls], ['POST', 'GET', 'GET', 'GET'])
        self.assertTrue(recovered.records[0]['validatedResult'])

    def test_post_failed_or_expired_without_get_proof_remains_pending(self):
        for state in ['FAILED', 'EXPIRED']:
            with self.subTest(state=state):
                path = Path(self.tmp.name) / 'private.json'
                if path.exists():
                    path.unlink()
                runner = self.runner([self.accepted(state), outcome()])
                self.clock.interrupt = True
                runner.workflow(0)
                self.assertFalse(runner.summary()['owned_api_business_terminal'])
                self.assertNotIn('persistedTerminalStatus', runner.records[0])
                self.clock.interrupt = False

    def test_cli_locked_failure_does_not_load_cohort_or_send_traffic(self):
        path = Path(self.tmp.name) / 'private.json'
        lock = m.JournalLock(path)
        self.addCleanup(lock.close)
        flags = ['--mode', 'recovery', '--state-file', str(path), '--concurrency', '5']
        for flag in ['accounts-file', 'fixture-dir', 'support-dir', 'payment-module', 'cert-file', 'key-file']:
            flags.extend(['--' + flag, 'unused'])
        with patch.object(m, 'load_accounts') as accounts, contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(m.main(flags), 2)
            accounts.assert_not_called()
        self.assertFalse(path.exists())

    def test_lock_rejects_wrong_owner(self):
        path = Path(self.tmp.name) / 'private.json'
        owner = m.os.getuid()
        with patch.object(m.os, 'getuid', return_value=owner + 1):
            with self.assertRaisesRegex(ValueError, 'owner-only'):
                m.JournalLock(path)

    def test_retry_after_seconds_and_date(self):
        self.assertEqual(m.retry_after_seconds('40', now=0), 40)
        self.assertEqual(m.retry_after_seconds('Thu, 01 Jan 1970 00:01:00 GMT', now=0), 60)
        for value in ['-1', 'nan', 'garbage', '1.5', None]:
            self.assertIsNone(m.retry_after_seconds(value, now=0))

    def test_429_is_retryable_not_business_rejection(self):
        self.assertEqual(m.admission_class(outcome(429, {'code': 'RATE_LIMITED'})), 'retryable')
        self.assertEqual(m.admission_class(outcome(503)), 'retryable')

    def test_summary_reports_all_attempt_denominators_and_timeout_censoring(self):
        runner = self.runner([])
        runner.stats['history'] = [
            dict(outcome(200, valid=True), latency_ms=2000),
            dict(outcome(200, valid=True), latency_ms=3000),
            dict(outcome(200, valid=True), latency_ms=15001),
            dict(outcome(503), latency_ms=100),
            dict(outcome(), latency_ms=16000, error='TimeoutError'),
        ]
        summary = runner.summary()
        metric = summary['metrics']['history']
        self.assertEqual(metric['total_attempts'], 5)
        self.assertEqual(metric['successful'], 3)
        self.assertEqual(metric['valid_within_timeout'],
                         dict(count=2, percent=40, timeout_ms=15000))
        self.assertEqual(metric['slo'],
                         dict(count=1, percent=20, limit_ms=2000, provisional=False))
        self.assertEqual(metric['successful_latency_ms'], metric['latency_ms'])
        self.assertEqual(metric['latency_ms']['p50'], 3000)
        self.assertEqual(metric['latency_ms']['p95'], 15001)
        elapsed = metric['observed_elapsed_all_attempts_ms']
        self.assertEqual(elapsed['p50'], 3000)
        self.assertEqual(elapsed['p95'], 16000)
        self.assertEqual(elapsed['timeout_censored_count'], 1)
        self.assertEqual(elapsed['measurement'], 'observed_elapsed_including_censored_timeouts')
        self.assertFalse(summary['checks']['history']['passed'])
        self.assertEqual(summary['verified_terminal_status_counts'], {})
        self.assertEqual(summary['pending_or_unknown'], 1)

    def test_summary_slo_limits_are_inclusive_and_confirm_is_provisional(self):
        runner = self.runner([])
        for group, limit in [('poll', 2000), ('admission_reference', 5000),
                             ('admission_ideation', 5000), ('payment_confirm', 5000)]:
            runner.stats[group] = [dict(outcome(200, valid=True), latency_ms=limit),
                                   dict(outcome(200, valid=True), latency_ms=limit + 1)]
            metric = runner.summary()['metrics'][group]
            self.assertEqual(metric['slo'], dict(count=1, percent=50, limit_ms=limit,
                                               provisional=group == 'payment_confirm'))
        runner.stats['payment_checkout'] = [dict(outcome(201, valid=True), latency_ms=15000)]
        metric = runner.summary()['metrics']['payment_checkout']
        self.assertIsNone(metric['slo'])
        self.assertEqual(metric['valid_within_timeout']['count'], 1)
        runner.stats['history'] = []
        metric = runner.summary()['metrics']['history']
        self.assertIsNone(metric['slo']['percent'])
        self.assertIsNone(metric['valid_within_timeout']['percent'])
        self.assertIsNone(metric['observed_elapsed_all_attempts_ms']['p95'])
        runner.stats['completion_reference'] = [17000]
        self.assertEqual(runner.summary()['metrics']['completion_reference'],
                         dict(n=1, latency_ms=m.percentiles([17000])))

    def test_summary_verified_terminal_counts_require_existing_proof(self):
        runner = self.runner([])
        runner.records = [
            dict(status='COMPLETED', validatedResult=True, persistedTerminalStatus='COMPLETED'),
            dict(status='COMPLETED', persistedTerminalStatus='COMPLETED'),
            dict(status='FAILED', persistedTerminalStatus='FAILED'),
            dict(status='FAILED'), dict(status='UNKNOWN_ADMISSION'), dict(status='PAID'),
            dict(status='CONTRACT_FAILURE', persistedTerminalStatus='COMPLETED'),
            dict(status='REJECTED'), dict(status='PAYMENT_FAILED'),
        ]
        summary = runner.summary()
        self.assertEqual(summary['verified_terminal_status_counts'],
                         dict(COMPLETED=1, FAILED=1, PAID=1))
        self.assertEqual(summary['pending_or_unknown'], 3)
        self.assertEqual(summary['completed'], 2)
        self.assertFalse(summary['owned_api_business_terminal'])

    def test_payment_client_exception_does_not_report_verified_business_failure(self):
        runner = self.runner([])
        runner.accounts[0]['kind'] = runner.records[0]['kind'] = 'payment'
        class BrokenProvider:
            def run_payment(self, adapter, user, run_id):
                raise RuntimeError('client failure before provider outcome')
        runner.provider = BrokenProvider()
        runner.payment(0)
        self.assertEqual(runner.records[0]['status'], 'PAYMENT_FAILED')
        self.assertEqual(runner.summary()['verified_terminal_status_counts'], {})
        # Compatibility predicate remains unchanged; this is reporting only.
        self.assertTrue(runner.summary()['owned_api_business_terminal'])

if __name__ == '__main__':
    unittest.main()
