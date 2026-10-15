"""One calibrated mixed-load phase; Linux stdlib, real local API, external fake Toss only.

Private input: list of {jwt,userUuid,kind,sourceIp?,seedSources?}.
kind: reference, ideation, payment; seedSources: [{sourceId,referenceAnalysisId}, ...].
The supplied cohort must match 40/40/20 exactly and have distinct JWT subjects.
Supply external capacity-mixed-load.py validator in --support-dir and fake payment adapter via CLI.
Default baseline never automatically replays admissions. Recovery is separate, journal-based, GET-only for known IDs.
"""
import argparse
import base64
from collections import Counter, defaultdict
import datetime
import email.utils
import fcntl
import hashlib
import http.client
import importlib.util
import ipaddress
import json
import math
import os
from pathlib import Path
import re
import random
import stat
import threading
import time
import uuid

REF = '/api/v1/reference-analyses'
IDEA = '/api/v1/reference-ideations'
HISTORY = '/api/v1/history?page=0&size=20&includeMetadata=true&sort=NEWEST'
PLATFORMS = ('YT', 'IG', 'TT')
TERMINAL = {'COMPLETED', 'FAILED', 'EXPIRED'}
STATES = TERMINAL | {'QUEUED', 'METADATA_PENDING', 'ANALYZING', 'PERSISTING'}
TIMEOUT = 15
BODY_LIMIT = 2 * 1024 * 1024


def load_module(path, name):
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def utc_now():
    return datetime.datetime.now(datetime.timezone.utc).isoformat()


def percentiles(values):
    values = sorted(values)
    return {label: values[math.ceil(len(values) * fraction) - 1] if values else None
            for label, fraction in [('p50', .5), ('p90', .9), ('p95', .95), ('p99', .99), ('max', 1)]}


def mix_plan(concurrency):
    if type(concurrency) is not int or concurrency < 5 or concurrency % 5:
        raise ValueError('Concurrency must be a positive multiple of 5')
    references = concurrency * 2 // 5
    return [('reference', PLATFORMS[i % 3]) for i in range(references)] + [
        ('ideation', None)] * references + [('payment', None)] * (concurrency // 5)


def source_url(platform, index):
    if type(index) is not int or not 0 <= index < 1000:
        raise ValueError('Fixture source index must be 0..999')
    return {'YT': f'https://www.youtube.com/shorts/capacity{index:03d}',
            'IG': f'https://www.instagram.com/reel/capacity_fixture_{index:03d}/',
            'TT': f'https://www.tiktok.com/@capacity_fixture/video/741{index:016d}'}[platform]


def reference_body(platform, index):
    return {'sourceUrl': source_url(platform, index), 'title': 'capacity calibrated workload',
            'categoryIds': [], 'memo': 'capacity calibrated workload'}


def ideation_body(seeds):
    if len(seeds) != 2:
        raise ValueError('Two completed owned seeds required')
    return {'sources': [{field: seed[field] for field in ('sourceId', 'referenceAnalysisId')} for seed in seeds]}


def validate_history_fixture(payload, expected_total):
    if (not isinstance(payload,dict)
            or type(payload.get('page')) is not int or payload['page']!=0
            or type(payload.get('size')) is not int or payload['size']!=20
            or payload.get('hasPrevious') is not False
            or payload.get('hasNext') is not False
            or not isinstance(payload.get('items'),list)
            or len(payload['items'])!=expected_total):
        raise ValueError('Combined history fixture count mismatch')


def admission_class(response):
    status = response.get('status')
    if status in (200, 202) and response.get('valid'):
        return 'accepted'
    if status in (429, 503):
        return 'retryable'
    if (status is not None and 400 <= status < 500
            and isinstance(response.get('payload'), dict)
            and any(k in response['payload'] for k in ('code', 'error', 'message'))
            and response.get('error') in (None, 'http_status_or_schema')):
        return 'rejected'
    return 'unknown'


def retry_after_seconds(value, *, now=None):
    """Valid delta seconds or HTTP date; never silently shorten server delay."""
    if not isinstance(value, str):
        return None
    value = value.strip()
    if re.fullmatch(r'[0-9]+', value):
        try:
            return float(int(value))
        except (ValueError, OverflowError):
            return None
    try:
        parsed = email.utils.parsedate_to_datetime(value)
        if parsed.tzinfo is None:
            return None
        return max(0, parsed.timestamp() - (time.time() if now is None else now))
    except (TypeError, ValueError, OverflowError):
        return None


def canonical_uuid(value):
    parsed = str(uuid.UUID(value))
    if parsed != value:
        raise ValueError('Canonical UUID required')
    return parsed


def load_accounts(path, concurrency):
    fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW)
    with os.fdopen(fd) as stream:
        info = os.fstat(stream.fileno())
        if not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid() or info.st_mode & 0o077:
            raise ValueError('Accounts must be owner-only regular file')
        raw = stream.read(1024 * 1024 + 1)
    if len(raw) > 1024 * 1024:
        raise ValueError('Account input too large')
    rows = json.loads(raw)
    plan = mix_plan(concurrency)
    if not isinstance(rows, list) or len(rows) != concurrency:
        raise ValueError('Exactly concurrency accounts required')
    wanted = Counter(kind for kind, _ in plan)
    if Counter(a.get('kind') for a in rows) != wanted:
        raise ValueError('Account kinds must match 40/40/20 cohort')
    ordered = [a for kind in ('reference', 'ideation', 'payment') for a in rows if a['kind'] == kind]
    users, addresses = set(), set()
    for slot, account in enumerate(ordered):
        token = account['jwt']
        if not isinstance(token, str) or '\n' in token or '\r' in token:
            raise ValueError('Invalid JWT input')
        parts = token.split('.')
        if len(parts) != 3:
            raise ValueError('JWT required')
        claims = json.loads(base64.urlsafe_b64decode(parts[1] + '=' * (-len(parts[1]) % 4)))
        user = canonical_uuid(account['userUuid'])
        if claims.get('sub') != user or user in users:
            raise ValueError('Distinct JWT subject matching userUuid required')
        users.add(user)
        address = account.setdefault('sourceIp', f'127.1.{slot // 254}.{slot % 254 + 1}')
        if not ipaddress.ip_address(address).is_loopback or address in addresses:
            raise ValueError('Distinct loopback sourceIp required')
        addresses.add(address)
        account['platform'] = plan[slot][1]
    return ordered


def allowed_path(method, path):
    if method == 'GET':
        return (path == HISTORY or path == '/api/v1/user/plan'
                or path == REF + '?page=0&size=100&status=COMPLETED&sort=CREATED_AT_DESC'
                or bool(re.fullmatch(r'/api/v1/reference-(?:analyses|ideations)/[0-9a-f-]{36}', path)))
    return method == 'POST' and (path in (REF, IDEA,
        '/api/v1/user/billing/checkout-sessions',
        '/api/v1/user/billing/toss/billing-authorizations/confirm')
        or bool(re.fullmatch(r'/api/v1/user/billing/subscriptions/[0-9a-f-]{36}/cancel', path)))


def request(account, method, path, body=None, key=None):
    if not allowed_path(method, path):
        raise ValueError('Unsupported local API request')
    started = time.monotonic()
    result = {'status': None, 'payload': None, 'valid': False, 'error': None}
    port = account.get('_apiPort', 18081)
    if port not in (8080, 18081):
        raise ValueError('Unsupported temporary API port')
    conn = http.client.HTTPConnection('127.0.0.1', port, timeout=TIMEOUT,
                                     source_address=(account['sourceIp'], 0))
    try:
        headers = {'Authorization': 'Bearer ' + account['jwt'], 'Accept': 'application/json'}
        if key:
            headers['Idempotency-Key'] = key
        data = None
        if body is not None:
            data = json.dumps(body, allow_nan=False).encode()
            headers['Content-Type'] = 'application/json'
        conn.request(method, path, data, headers)
        response = conn.getresponse()
        result['status'] = response.status
        result['retry_after'] = response.getheader('Retry-After')
        raw = bytearray()
        while len(raw) <= BODY_LIMIT:
            remaining = started + TIMEOUT - time.monotonic()
            if remaining <= 0:
                raise TimeoutError('Request deadline')
            if conn.sock is not None:
                conn.sock.settimeout(remaining)
            chunk = response.read1(min(65536, BODY_LIMIT + 1 - len(raw)))
            if not chunk:
                break
            raw.extend(chunk)
        if len(raw) > BODY_LIMIT:
            raise ValueError('Response body too large')
        result['payload'] = json.loads(raw)
        result['valid'] = response.status in (200, 201, 202) and isinstance(result['payload'], dict)
        if not result['valid']:
            result['error'] = 'http_status_or_schema'
    except Exception as exc:
        # Exception class only; no credential, body, URL or provider keys in summaries.
        result['error'] = type(exc).__name__
    finally:
        conn.close()
    result['latency_ms'] = (time.monotonic() - started) * 1000
    return result


class JournalLock:
    """One generator/recovery owner across atomic journal replacements.

    Keep the stable lock file in place after releasing it. Removing it would let
    another process lock a new inode while a previous owner holds the old inode.
    """
    def __init__(self, state_file):
        self.fd = os.open(str(state_file) + '.lock',
                          os.O_RDWR | os.O_CREAT | os.O_NOFOLLOW | os.O_NONBLOCK, 0o600)
        try:
            info = os.fstat(self.fd)
            if not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid() or info.st_mode & 0o077:
                raise ValueError('Journal lock must be owner-only regular file')
            try:
                fcntl.flock(self.fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
            except BlockingIOError:
                raise ValueError('Journal already owned by another runner') from None
        except BaseException:
            os.close(self.fd)
            self.fd = None
            raise

    def close(self):
        if self.fd is not None:
            os.close(self.fd)
            self.fd = None


def verified_terminal(record):
    state = record['status']
    if state == 'COMPLETED':
        return (record.get('validatedResult') is True
                and record.get('persistedTerminalStatus') == 'COMPLETED')
    if state in ('FAILED', 'EXPIRED'):
        return record.get('persistedTerminalStatus') == state
    if state == 'CONTRACT_FAILURE':
        return record.get('persistedTerminalStatus') == 'COMPLETED'
    return state in ('PAID', 'REJECTED', 'PAYMENT_FAILED')


class Runner:
    def __init__(self, accounts, state_file, fixtures, validator, provider, *, source_offset=0,
                 min_seconds=60, max_seconds=600, request_fn=request, mode='capacity-baseline',
                 clock_fn=time.monotonic, wait_fn=None, random_fn=random.uniform):
        self.accounts, self.state_file = accounts, Path(state_file)
        self.fixtures, self.validator, self.provider = fixtures, validator, provider
        self.source_offset, self.min_seconds, self.max_seconds = source_offset, min_seconds, max_seconds
        count = sum(a['kind'] == 'reference' for a in accounts)
        if source_offset < 0 or source_offset + count > 1000:
            raise ValueError('Reference URLs must fit unique fixture range')
        if not 60 <= min_seconds <= max_seconds <= 600:
            raise ValueError('Phase budget must be 60..600 seconds')
        if mode not in ('capacity-baseline', 'retry-resilience', 'recovery'):
            raise ValueError('Unsupported measurement mode')
        self.mode = mode
        if mode == 'recovery':
            self.max_seconds = min(max_seconds, 120)
        self.admission_attempt_bound = 1 if mode == 'capacity-baseline' else 3
        self.clock, self.random = clock_fn, random_fn
        self.request_fn = request_fn
        self.run_id = uuid.uuid4().hex
        self.lock, self.stop = threading.RLock(), threading.Event()
        self.wait = wait_fn or self.stop.wait
        self.stats = defaultdict(list)
        self.records = [{'slot': i, 'userUuid': a['userUuid'], 'kind': a['kind'],
                         'platform': a['platform'], 'status': 'PLANNED',
                         'idempotencyKey': 'capacity-' + self.run_id + '-' + str(i)}
                        for i, a in enumerate(accounts)]
        self.started = None
        self.cause = None
        self.history_rounds = Counter()
        if mode == 'recovery':
            self.restore()
        else:
            self.save(initial=True)

    def restore(self):
        """Explicit recovery reads the original owner-only journal, never new run keys."""
        fd = os.open(self.state_file, os.O_RDONLY | os.O_NOFOLLOW)
        with os.fdopen(fd) as stream:
            info = os.fstat(stream.fileno())
            if not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid() or info.st_mode & 0o077:
                raise ValueError('Journal must be owner-only regular file')
            raw = stream.read(2 * 1024 * 1024 + 1)
        if len(raw) > 2 * 1024 * 1024:
            raise ValueError('Journal too large')
        state = json.loads(raw)
        run_id, records = state.get('runId'), state.get('resources')
        if not isinstance(run_id, str) or not re.fullmatch('[0-9a-f]{32}', run_id):
            raise ValueError('Invalid original run ID')
        if not isinstance(records, list) or len(records) != len(self.accounts):
            raise ValueError('Recovery cohort mismatch')
        for slot, (record, account) in enumerate(zip(records, self.accounts)):
            if (not isinstance(record, dict) or record.get('slot') != slot
                    or any(record.get(k) != account[k] for k in ('userUuid', 'kind', 'platform'))
                    or record.get('idempotencyKey') != f'capacity-{run_id}-{slot}'):
                raise ValueError('Recovery account or key mismatch')
            if type(record.get('admissionPostAttempts', 1)) is not int or not 0 <= record.get('admissionPostAttempts', 1) <= 3:
                raise ValueError('Invalid original attempt count')
            if record.get('id'):
                canonical_uuid(record['id'])
            if record['kind'] != 'payment' and record.get('status') != 'PLANNED':
                body = record.get('body')
                if not isinstance(body, dict):
                    raise ValueError('Recovery requires original body')
                if record['kind'] == 'reference':
                    if (body.get('title') != 'capacity calibrated workload'
                            or body.get('categoryIds') != [] or body.get('memo') != 'capacity calibrated workload'
                            or not any(body.get('sourceUrl') == source_url(record['platform'], i) for i in range(1000))
                            or set(body) != {'sourceUrl', 'title', 'categoryIds', 'memo'}):
                        raise ValueError('Invalid original reference body')
                else:
                    sources = body.get('sources')
                    if not isinstance(sources, list) or len(sources) != 2 or set(body) != {'sources'}:
                        raise ValueError('Invalid original ideation body')
                    for source in sources:
                        if set(source) != {'sourceId', 'referenceAnalysisId'}:
                            raise ValueError('Invalid original source')
                        for value in source.values():
                            canonical_uuid(value)
        self.run_id, self.records = run_id, records

    def save(self, initial=False):
        with self.lock:
            state = {'runId': self.run_id, 'updatedAt': utc_now(), 'cause': self.cause,
                     'mode': self.mode, 'resources': self.records}
            if initial and self.state_file.exists():
                raise ValueError('Refuse existing private journal')
            temporary = str(self.state_file) + '.' + uuid.uuid4().hex + '.tmp'
            fd = os.open(temporary, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600)
            with os.fdopen(fd, 'w') as stream:
                os.fchmod(stream.fileno(), 0o600)
                json.dump(state, stream, allow_nan=False)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temporary, self.state_file)

    def update(self, slot, **fields):
        with self.lock:
            self.records[slot].update(fields)
            self.save()

    def measured(self, slot, group, method, path, body=None, key=None):
        response = self.request_fn(self.accounts[slot], method, path, body, key)
        if group == 'history' and response['valid']:
            response['valid'] = isinstance(response['payload'].get('items'), list)
            if not response['valid']:
                response['error'] = 'invalid_history_response'
        with self.lock:
            self.stats[group].append({k: response.get(k) for k in ('status', 'valid', 'error', 'latency_ms')})
        return response

    def prepare(self):
        # Preparation reads only; never seed new workflows inside benchmark setup.
        for slot, account in enumerate(self.accounts):
            plan = self.request_fn(account, 'GET', '/api/v1/user/plan')
            if not plan['valid']:
                raise ValueError('Preflight plan read failed')
            history=self.request_fn(account,'GET',HISTORY)
            if not history['valid']:
                raise ValueError('Preflight combined history read failed')
            validate_history_fixture(history['payload'],0 if account['kind']=='payment' else 20)
            if account['kind'] == 'payment':
                self.provider.register_customer(account['userUuid'])
            elif account['kind'] == 'ideation':
                response = self.request_fn(account, 'GET', REF + '?page=0&size=100&status=COMPLETED&sort=CREATED_AT_DESC')
                items = response['payload'].get('items', []) if response['valid'] else []
                candidates = [x for x in items if x.get('status') == 'COMPLETED'] + account.get('seedSources', [])
                seeds, seen = [], set()
                for candidate in candidates:
                    source = candidate.get('sourceId')
                    if source in seen:
                        continue
                    try:
                        rid = canonical_uuid(candidate.get('referenceAnalysisId'))
                        canonical_uuid(source)
                    except (ValueError, TypeError, AttributeError):
                        continue
                    # This authenticated GET establishes server ownership and current completion.
                    owned = self.request_fn(account, 'GET', REF + '/' + rid)
                    payload = owned.get('payload')
                    if owned['valid'] and payload.get('status') == 'COMPLETED' and payload.get('sourceId') == source:
                        seeds.append({'sourceId': source, 'referenceAnalysisId': rid})
                        seen.add(source)
                    if len(seeds) == 2:
                        break
                account['seedSources'] = seeds
                ideation_body(seeds)
        self.save()

    def history(self, slot, barrier):
        barrier.wait()
        next_read = time.monotonic()
        while not self.stop.is_set():
            self.measured(slot, 'history', 'GET', HISTORY)
            with self.lock:
                self.history_rounds[slot] += 1
            next_read += 3
            # At most one in-flight history read per account; no unbounded catch-up backlog.
            self.stop.wait(max(0, next_read - time.monotonic()))
            next_read = max(next_read, time.monotonic())

    def validate_identity(self, record, payload):
        kind = record['kind']
        rid = canonical_uuid(payload.get('referenceAnalysisId' if kind == 'reference' else 'referenceIdeationId'))
        if record.get('id') and record['id'] != rid:
            raise ValueError('Resource identity changed')
        if payload.get('status') not in STATES:
            raise ValueError('Unknown business state')
        if kind == 'reference':
            source = canonical_uuid(payload.get('sourceId'))
            if record.get('sourceId') and record['sourceId'] != source:
                raise ValueError('Source identity changed')
            if payload.get('sourceUrl') != record['body']['sourceUrl']:
                raise ValueError('Source URL changed')
        else:
            source = None
            seeds = record['body']['sources']
            if payload.get('sourceIds') != [s['sourceId'] for s in seeds]:
                raise ValueError('Ideation source IDs changed')
            sources = payload.get('sources')
            if not isinstance(sources, list) or len(sources) != 2 or any(
                    any(s.get(k) != expected[k] for k in ('sourceId', 'referenceAnalysisId'))
                    for s, expected in zip(sources, seeds)):
                raise ValueError('Ideation source provenance changed')
        return rid, source

    def workflow(self, slot):
        account, record = self.accounts[slot], self.records[slot]
        kind, platform = record['kind'], record['platform']
        recovering = self.mode == 'recovery'
        if recovering and (verified_terminal(record) or record['status'] == 'PLANNED'):
            return
        body = record['body'] if recovering else (
            reference_body(platform, self.source_offset + slot) if kind == 'reference'
            else ideation_body(account['seedSources']))
        path = REF if kind == 'reference' else IDEA
        first = self.clock()
        if recovering and record.get('id'):
            rid = record['id']
            payload = {'status': 'QUEUED'}
        else:
            # A single baseline submission measures offered load without amplification.
            self.update(slot, status='UNKNOWN_ADMISSION' if recovering else 'ADMITTING',
                        body=body, **({} if recovering else {'postStartedAt': utc_now(), 'admissionPostAttempts': 0}))
            deadline = first + 120
            bound = max(0, 3 - record.get('admissionPostAttempts', 1)) if recovering else self.admission_attempt_bound
            for attempt in range(bound):
                if self.stop.is_set():
                    return
                # Recovery replays are delayed too; measurement's first submission is immediate.
                if attempt or recovering:
                    delay = self.random(15 * (2 ** (attempt if recovering else attempt - 1)),
                                        30 * (2 ** (attempt if recovering else attempt - 1)))
                    if recovering and attempt == 0:
                        not_before = record.get('retryNotBeforeUnix')
                        if isinstance(not_before, (int, float)) and math.isfinite(not_before):
                            delay = max(delay, not_before - time.time())
                    if attempt:
                        server_delay = retry_after_seconds(response.get('retry_after'))
                        if server_delay is not None:
                            delay = max(delay, server_delay)
                    if self.clock() + delay + TIMEOUT > deadline or self.wait(delay):
                        return
                if self.stop.is_set() or self.clock() + TIMEOUT > deadline:
                    return
                self.update(slot, admissionPostAttempts=record.get('admissionPostAttempts', 1 if recovering else 0) + 1,
                            recoveryPostAttempts=record.get('recoveryPostAttempts', 0) + int(recovering))
                response = self.measured(slot, 'admission_' + kind if attempt == 0 and not recovering else 'reconciliation',
                                         'POST', path, body, record['idempotencyKey'])
                classification = admission_class(response)
                if classification == 'rejected':
                    self.update(slot, status='REJECTED', httpStatus=response['status'])
                    return
                if classification == 'accepted':
                    try:
                        rid, source = self.validate_identity(record, response['payload'])
                        self.update(slot, id=rid, sourceId=source,
                                    status='PERSISTED_TERMINAL_PENDING' if response['payload']['status'] in TERMINAL else response['payload']['status'],
                                    lastObservedBusinessStatus=response['payload']['status'])
                        break
                    except (ValueError, TypeError, AttributeError):
                        classification = 'unknown'
                server_delay = retry_after_seconds(response.get('retry_after'))
                self.update(slot, status='UNKNOWN_ADMISSION', httpStatus=response['status'],
                            retryNotBeforeUnix=time.time() + server_delay if server_delay is not None else None)
            else:
                return
            payload = response['payload']
        # Completion requires authenticated persisted GET, even if POST returns terminal.
        persisted = self.measured(slot, 'poll', 'GET', path + '/' + rid)
        if persisted['valid']:
            try:
                self.validate_identity(record, persisted['payload'])
            except (ValueError, TypeError, AttributeError):
                self.update(slot, status='CONTRACT_FAILURE_PENDING')
                return
            payload = persisted['payload']
            self.observe_persisted(slot, payload)
        else:
            payload = dict(payload, status='QUEUED')
        while not self.stop.is_set():
            state = payload['status']
            if state in TERMINAL:
                if state == 'COMPLETED':
                    try:
                        digest = self.validator.validate_result(kind, payload,
                            [s['sourceId'] for s in body.get('sources', [])], self.fixtures)
                    except Exception:
                        self.update(slot, status='CONTRACT_FAILURE', businessStatus=state)
                        return
                    elapsed = (self.clock() - first) * 1000
                    self.update(slot, status='COMPLETED', validatedResult=True, resultDigest=digest, completionMs=elapsed)
                    with self.lock:
                        self.stats['completion_' + kind].append(elapsed)
                        if platform:
                            self.stats['completion_reference_' + platform].append(elapsed)
                else:
                    self.update(slot, status=state)
                return
            if recovering and self.clock() + 2.5 + TIMEOUT > first + 120:
                return
            if self.wait(2.5):
                return
            if recovering and self.clock() + TIMEOUT > first + 120:
                return
            response = self.measured(slot, 'poll', 'GET', path + '/' + rid)
            if not response['valid']:
                continue  # Owned workflow remains pending; GET timeout cannot establish terminal failure.
            try:
                self.validate_identity(record, response['payload'])
            except Exception:
                self.update(slot, status='CONTRACT_FAILURE_PENDING', lastObservedBusinessStatus=state)
                return
            payload = response['payload']
            self.observe_persisted(slot, payload)

    def observe_persisted(self, slot, payload):
        state = payload['status']
        fields = {'lastObservedBusinessStatus': state}
        if state in TERMINAL:
            fields['persistedTerminalStatus'] = state
        # Completed output must pass validation before it becomes terminal.
        fields['status'] = 'PERSISTED_TERMINAL_PENDING' if state == 'COMPLETED' else state
        self.update(slot, **fields)

    def payment(self, slot):
        account, record = self.accounts[slot], self.records[slot]
        if self.mode == 'recovery':
            return  # UNKNOWN_PAYMENT requires separate authoritative provider reconciliation.
        started = time.monotonic()
        self.update(slot, status='ADMITTING', postStartedAt=utc_now())
        unknown = False
        def adapter(method, path, *, user, json, headers):
            nonlocal unknown
            if user != account['userUuid'] or self.stop.is_set():
                raise ValueError('Unknown account or stopped phase')
            stage = 'checkout' if path.endswith('checkout-sessions') else 'confirm'
            self.update(slot, paymentStage=stage, status='PAYMENT_' + stage.upper() + '_PENDING')
            response = self.measured(slot, 'payment_' + stage, method, path, json,
                                     headers.get('Idempotency-Key'))
            payload = response.get('payload')
            if admission_class(response) in ('unknown', 'retryable') or response['status'] in (200, 201, 202):
                unknown = True
                self.update(slot, status='UNKNOWN_PAYMENT', paymentStage=stage)
            if isinstance(payload, dict):
                fields = {k: payload[k] for k in ('checkoutSessionId', 'subscriptionId', 'paymentTransactionId') if k in payload}
                self.update(slot, **fields)
            if response['status'] is None:
                raise TimeoutError('Unknown payment transport outcome')
            return response['status'], payload
        try:
            result = self.provider.run_payment(adapter, account['userUuid'], self.run_id)
            elapsed = (time.monotonic() - started) * 1000
            self.update(slot, status='PAID', subscriptionId=result['subscriptionId'],
                        paymentTransactionId=result['paymentTransactionId'],
                        checkoutSessionId=result['checkoutSessionId'], completionMs=elapsed)
            with self.lock:
                self.stats['completion_payment'].append(elapsed)
        except Exception:
            self.update(slot, status='UNKNOWN_PAYMENT' if unknown else 'PAYMENT_FAILED')

    def action(self, slot, barrier):
        barrier.wait()
        if self.stop.is_set():
            return
        try:
            (self.payment if self.accounts[slot]['kind'] == 'payment' else self.workflow)(slot)
        except Exception:
            # After first POST, unclassified client errors cannot safely establish failure.
            self.update(slot, status='UNKNOWN_CLIENT_OUTCOME')

    def summary(self):
        with self.lock:
            statuses = Counter(r['status'] for r in self.records)
            pending = sum(not verified_terminal(r) for r in self.records)
            limits = {'history': 2000, 'poll': 2000, 'admission_reference': 5000,
                      'admission_ideation': 5000, 'payment_confirm': 5000}
            metrics = {}
            for group, samples in self.stats.items():
                if group.startswith('completion_'):
                    metrics[group] = {'n': len(samples), 'latency_ms': percentiles(samples)}
                    continue
                successful = [s['latency_ms'] for s in samples if s['valid']]
                total = len(samples)
                within_timeout = sum(s['valid'] and s['latency_ms'] <= TIMEOUT * 1000 for s in samples)
                limit = limits.get(group)
                slo_count = sum(s['valid'] and s['latency_ms'] <= limit for s in samples) if limit is not None else None
                observed_elapsed = percentiles([s['latency_ms'] for s in samples])
                observed_elapsed.update(
                    measurement='observed_elapsed_including_censored_timeouts',
                    timeout_censored_count=sum(s['error'] == 'TimeoutError' for s in samples))
                metrics[group] = {'n': len(samples), 'successful': len(successful),
                    'total_attempts': total,
                    'valid_within_timeout': {'count': within_timeout,
                        'percent': 100 * within_timeout / total if total else None, 'timeout_ms': TIMEOUT * 1000},
                    'slo': {'count': slo_count, 'percent': 100 * slo_count / total if total else None,
                        'limit_ms': limit, 'provisional': group == 'payment_confirm'} if limit is not None else None,
                    'status_counts': dict(Counter(str(s['status']) for s in samples)),
                    'error_counts': dict(Counter(s['error'] or 'invalid_response' for s in samples if not s['valid'])),
                    'latency_ms': percentiles(successful), 'successful_latency_ms': percentiles(successful),
                    'observed_elapsed_all_attempts_ms': observed_elapsed}
            checks = {group: {'p95_limit_ms': limit, 'provisional': group == 'payment_confirm',
                'passed': (metrics.get(group, {}).get('latency_ms', {}).get('p95') is not None
                    and metrics[group]['latency_ms']['p95'] <= limit
                    and metrics[group]['n'] == metrics[group]['successful'])}
                for group, limit in limits.items()}
            success = sum((r['status'] == 'COMPLETED' and verified_terminal(r)) or r['status'] == 'PAID' for r in self.records)
            return {'kind': 'calibrated_mixed_phase', 'run_id': self.run_id, 'end_utc': utc_now(),
                'mode': self.mode, 'admission_post_attempt_bound_per_account': 2 if self.mode == 'recovery' else self.admission_attempt_bound,
                'admission_total_post_attempt_bound_per_account': 3 if self.mode != 'capacity-baseline' else 1,
                'admission_recovery_budget_seconds': 120,
                'admission_retry_count': sum(max(0, r.get('admissionPostAttempts', 0) - 1) for r in self.records),
                'admission_post_attempts': sum(r.get('admissionPostAttempts', 0) for r in self.records),
                'unknown_admission': statuses['UNKNOWN_ADMISSION'],
                'recovery_post_attempts': sum(r.get('recoveryPostAttempts', 0) for r in self.records),
                'history_interval_seconds': 3, 'poll_interval_seconds': 2.5,
                'history_protection_enabled': False,
                'concurrency': len(self.accounts), 'mix_counts': dict(Counter(a['kind'] for a in self.accounts)),
                'platform_counts': dict(Counter(a['platform'] for a in self.accounts if a['platform'])),
                'wall_seconds': time.monotonic() - self.started if self.started else 0,
                'completion_measurement': ('recovery_start_to_validated_business_success_observed' if self.mode == 'recovery'
                                           else 'first_POST_start_to_validated_business_success_observed'),
                'completion_slo_ms': None, 'status_counts': dict(statuses), 'completed': success,
                'verified_terminal_status_counts': dict(Counter(r['status'] for r in self.records
                    if r['status'] in ('COMPLETED', 'FAILED', 'PAID') and verified_terminal(r))),
                'pending_or_unknown': pending, 'workflow_drain_requires_temporal_confirmation': True,
                'owned_api_business_terminal': pending == 0,
                'minimum_history_rounds_per_account': min(self.history_rounds.values(), default=0),
                'metrics': metrics, 'checks': checks, 'cause': self.cause,
                'phase_passed': pending == 0 and success == len(self.accounts) and all(x['passed'] for x in checks.values())}

    def run(self, emit=lambda row: print(json.dumps(row, allow_nan=False), flush=True)):
        self.started = time.monotonic()
        functions = (self.action,) if self.mode == 'recovery' else (self.action, self.history)
        barrier = threading.Barrier(len(self.accounts) * len(functions) + 1)
        threads = [threading.Thread(target=fn, args=(slot, barrier), daemon=True)
                   for slot in range(len(self.accounts)) for fn in functions]
        for thread in threads:
            thread.start()
        def watchdog():
            self.cause = 'phase_wall_watchdog'
            self.stop.set()
            self.save()
            emit(self.summary())
            os._exit(2)  # Stop only generator; pending/unknown owned resources stay in private journal.
        timer = threading.Timer(self.max_seconds, watchdog)
        timer.daemon = True
        timer.start()
        barrier.wait()
        next_snapshot = self.started + 15
        try:
            while time.monotonic() - self.started < self.max_seconds:
                actions = threads[::len(functions)]
                if (time.monotonic() - self.started >= self.min_seconds
                        and not any(t.is_alive() for t in actions)
                        and self.summary()['owned_api_business_terminal']):
                    break
                if time.monotonic() >= next_snapshot:
                    emit(self.summary())
                    next_snapshot += 15
                time.sleep(.1)
        except KeyboardInterrupt:
            self.cause = 'operator_interrupt'
        finally:
            self.stop.set()
            self.save()
            for thread in threads:
                thread.join(timeout=TIMEOUT + 1)
            timer.cancel()
        self.save()
        output = self.summary()
        emit(output)
        return output

    def cancel_subscriptions(self):
        """Explicit cleanup helper; invoke while fake-provider API configuration still active."""
        for slot, record in enumerate(self.records):
            sid = record.get('subscriptionId')
            if not sid or record.get('subscriptionCancelStatus') == 'CANCEL_SCHEDULED':
                continue
            response = self.request_fn(self.accounts[slot], 'POST',
                '/api/v1/user/billing/subscriptions/' + canonical_uuid(sid) + '/cancel', {})
            payload = response.get('payload')
            status = payload.get('status') if isinstance(payload, dict) else None
            self.update(slot, subscriptionCancelStatus=status if response['valid'] else 'UNKNOWN')
            if status != 'CANCEL_SCHEDULED':
                raise ValueError('Subscription cancellation not confirmed')


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--mode', choices=('capacity-baseline', 'retry-resilience', 'recovery'), default='capacity-baseline',
                        help='Baseline submits once; retry-resilience explicitly permits at most two same-key retries within 120s')
    parser.add_argument('--accounts-file', required=True)
    parser.add_argument('--concurrency', required=True, type=int)
    parser.add_argument('--state-file', required=True)
    parser.add_argument('--fixture-dir', required=True)
    parser.add_argument('--support-dir', required=True)
    parser.add_argument('--payment-module', required=True, help='External fake payment adapter; never store credentials or adapters in repo')
    parser.add_argument('--cert-file', required=True)
    parser.add_argument('--key-file', required=True)
    parser.add_argument('--source-offset', type=int, default=0)
    parser.add_argument('--api-port', type=int, default=18081, choices=(8080, 18081))
    parser.add_argument('--min-seconds', type=int, default=60)
    parser.add_argument('--max-seconds', type=int, default=600)
    parser.add_argument('--cancel-subscriptions', action='store_true', help='Compatibility flag; owned subscription cleanup is always required')
    args = parser.parse_args(argv)
    runner, server, journal_lock = None, None, None
    try:
        journal_lock = JournalLock(args.state_file)
        accounts = load_accounts(args.accounts_file, args.concurrency)
        for account in accounts:
            account['_apiPort'] = args.api_port
        mixed = load_module(Path(args.support_dir) / 'capacity-mixed-load.py', 'capacity_legacy_validator')
        fixtures = mixed.Fixtures(args.fixture_dir)
        payment = load_module(args.payment_module, 'capacity_payment_adapter')
        provider = payment.FakeProvider()
        runner = Runner(accounts, args.state_file, fixtures, mixed, provider,
                        source_offset=args.source_offset, min_seconds=args.min_seconds, max_seconds=args.max_seconds, mode=args.mode)
        if args.mode != 'recovery':
            runner.prepare()
            server, _ = provider.start(port=18231, certfile=args.cert_file, keyfile=args.key_file)
        output = runner.run()
        if output['owned_api_business_terminal'] and args.mode != 'recovery':
            runner.cancel_subscriptions()
        elif any(record.get('subscriptionId') for record in runner.records):
            runner.cause = 'pending_or_unknown_requires_reconciliation_before_cleanup'
            runner.save()
        return 0 if (output['owned_api_business_terminal'] if args.mode == 'recovery' else output['phase_passed']) else 1
    except Exception:
        if runner:
            runner.cause = 'client_setup_or_cleanup_failure'
            runner.save()
            print(json.dumps(runner.summary()), flush=True)
        else:
            print(json.dumps({'kind': 'calibrated_mixed_phase', 'cause': 'private_input_or_fixture_failure', 'traffic_started': False}), flush=True)
        return 2
    finally:
        try:
            if server:
                server.shutdown()
                server.server_close()
        finally:
            if journal_lock:
                journal_lock.close()

if __name__ == '__main__':
    raise SystemExit(main())
