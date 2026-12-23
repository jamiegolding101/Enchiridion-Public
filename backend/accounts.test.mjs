import test from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';
import { mkdtempSync, readFileSync, unlinkSync, rmdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { proofDigest } from './practitioners.mjs';
import { accountService } from './accounts.mjs';
import { openVault } from './vault.mjs';

const approval = { approved: true, hours: 1, recipient: 'sam', practice: 'fern',
  membership: 'fern-1', purpose: 'Appointment preparation', alerts: true,
  report: 'Fictional Sam walked by the river.' };

function fixture(t) {
  const folder = mkdtempSync(join(tmpdir(), 'sharing-unit-'));
  const path = join(folder, 'test.sqlite');
  const key = randomBytes(32);
  const codes = [randomBytes(32).toString('hex'), randomBytes(32).toString('hex')];
  const owner = { id: 'fictional-owner', password: randomBytes(24).toString('hex') };
  const reader = { id: 'sam', password: randomBytes(24).toString('hex') };
  const code = randomBytes(32).toString('hex');
  const directory = new Map([['sam', {
    name: 'Sam Reed', registration: 'fictional', membership: 'fern-1', registered: true,
    type: 'individual', practice: 'fern', until: 86400000, digest: proofDigest(code), codeUntil: 600000
  }]]);
  let time = 0;
  const options = { path, key, directory, now: () => time };
  let app = accountService({ ...options, accounts: [
    { ...owner, role: 'owner', recoveryCodes: codes }, { ...reader, role: 'practitioner' }
  ] });
  const session = app.handle(null, 'login', reader).body.token;
  assert.equal(app.handle(session, 'verify', { code }).status, 200);
  function stop() {
    app?.close();
    app = null;
  }
  t.after(() => {
    stop();
    unlinkSync(path);
    rmdirSync(folder);
  });
  return {
    path, key, owner, reader, stop, codes, options, code, directory,
    restart() { stop(); app = accountService(options); },
    advance(ms) { time += ms; },
    request: (...args) => app.handle(...args),
    login: credentials => app.handle(null, 'login', credentials).body.token
  };
}

test('accounts, history and revocation survive restart but sessions do not', t => {
  const f = fixture(t);
  const token = f.login(f.owner);
  const { link } = f.request(token, 'create', approval).body;
  assert.ok(link);
  f.restart();
  assert.equal(f.request(token, 'history', { link }).status, 401);
  const practitioner = f.login(f.reader);
  assert.equal(f.request(practitioner, 'open', { link }).body.report, approval.report);
  assert.equal(f.request(practitioner, 'revoke', { link }).status, 404);
  assert.equal(f.request(f.login(f.owner), 'revoke', { link }).status, 200);
  f.restart();
  assert.equal(f.request(f.login(f.reader), 'open', { link }).status, 404);
  assert.deepEqual(f.request(f.login(f.owner), 'history', { link }).body.events, ['approved', 'opened', 'revoked']);
});

test('wrong and unknown accounts fail alike, repeated failures persist for one minute', t => {
  const f = fixture(t);
  const bad = { ...f.owner, password: 'incorrect' };
  const attempt = credentials => f.request(null, 'login', credentials);
  assert.deepEqual(attempt(bad), attempt({ ...bad, id: 'absent' }));
  assert.equal(attempt({ ...f.reader, role: 'owner' }).status, 401);
  for (let i = 1; i < 5; i++) assert.equal(attempt(bad).status, 401);
  f.restart();
  assert.equal(attempt(f.owner).status, 401);
  f.advance(60000);
  assert.equal(attempt(f.owner).status, 200);
});

test('logout and the fifteen minute deadline invalidate sessions', t => {
  const f = fixture(t);
  const token = f.login(f.owner);
  assert.equal(f.request(token, 'logout', {}).status, 200);
  assert.equal(f.request(token, 'create', approval).status, 401);
  const next = f.login(f.owner);
  f.advance(900000);
  assert.equal(f.request(next, 'create', approval).status, 401);
});

test('no plaintext sample, invitation or credentials on disk and changed ciphertext fails closed', t => {
  const f = fixture(t);
  const token = f.login(f.owner);
  const { link } = f.request(token, 'create', approval).body;
  f.stop();
  const bytes = readFileSync(f.path);
  for (const value of [approval.report, f.owner.id, f.owner.password, ...f.codes, token, link])
    assert.equal(bytes.includes(value), false);
  assert.throws(() => openVault(f.path, randomBytes(32)));
  assert.throws(() => openVault(f.path, f.key, {}));
  const database = new DatabaseSync(f.path);
  database.exec('UPDATE vault SET encrypted = zeroblob(length(encrypted))');
  database.close();
  assert.throws(() => f.restart());
});

test('a failed update rolls back without changing the approved state', t => {
  const f = fixture(t);
  f.stop();
  const vault = openVault(f.path, f.key);
  try {
    assert.throws(() => vault.update(state => {
      state.accounts = [];
      throw new Error('Simulated interrupted change');
    }));
    assert.equal(vault.update(state => state.accounts.length), 2);
  } finally {
    vault.close();
  }
});

test('a single-use reset ends old sessions across processes without changing other accounts', t => {
  const f = fixture(t);
  const otherProcess = accountService(f.options);
  const oldSession = otherProcess.handle(null, 'login', f.owner).body.token;
  const reader = f.login(f.reader);
  const owner = f.login(f.owner);
  const { link } = f.request(owner, 'create', approval).body;
  const reset = { id: f.owner.id, code: f.codes[0], newPassword: randomBytes(32).toString('hex') };
  assert.equal(f.request(null, 'recover', reset).status, 200);
  assert.equal(f.request(owner, 'history', { link }).status, 401);
  assert.equal(otherProcess.handle(oldSession, 'history', { link }).status, 401);
  otherProcess.close();
  assert.equal(f.request(reader, 'open', { link }).status, 200);
  assert.equal(f.login(f.owner), undefined);
  f.restart();
  assert.equal(f.request(null, 'recover', { ...reset, newPassword: f.owner.password }).status, 401);
  const fresh = f.login({ id: reset.id, password: reset.newPassword });
  assert.deepEqual(f.request(fresh, 'history', { link }).body.events, ['approved', 'opened']);
  assert.equal(f.request(null, 'recover', {
    ...reset, code: f.codes[1], newPassword: randomBytes(32).toString('hex')
  }).status, 200);
});

test('recovery requires the correct account, a new password and no extra claims', t => {
  const f = fixture(t);
  const reset = { id: f.owner.id, code: f.codes[0], newPassword: randomBytes(32).toString('hex') };
  for (const change of [
    { id: f.reader.id }, { id: 'missing' }, { role: 'owner' }, { code: '' },
    { newPassword: 'short' }, { newPassword: f.owner.password }, { newPassword: f.codes[1] }
  ]) {
    assert.equal(f.request(null, 'recover', { ...reset, ...change }).status, 401);
  }
  assert.ok(f.login(f.owner));
  assert.equal(f.request(null, 'recover', reset).status, 200);
});

test('recovery throttling survives restart independently of ordinary login', t => {
  const f = fixture(t);
  const reset = { id: f.owner.id, code: f.codes[0], newPassword: randomBytes(32).toString('hex') };
  for (let attempt = 0; attempt < 5; attempt++) {
    assert.equal(f.request(null, 'recover', { ...reset, code: '0'.repeat(64) }).status, 401);
  }
  f.restart();
  assert.ok(f.login(f.owner));
  assert.equal(f.request(null, 'recover', reset).status, 401);
  f.advance(60000);
  assert.equal(f.request(null, 'recover', reset).status, 200);
});

test('one-use verification cannot follow a practitioner to a different membership', t => {
  const f = fixture(t);
  const owner = f.login(f.owner);
  const reader = f.login(f.reader);
  assert.equal(f.request(reader, 'verify', { code: f.code }).status, 404);
  const { link } = f.request(owner, 'create', approval).body;
  const record = f.directory.get('sam');
  record.membership = 'fern-2';
  assert.equal(f.request(reader, 'open', { link }).status, 404);
  const next = randomBytes(32).toString('hex');
  record.digest = proofDigest(next);
  assert.equal(f.request(reader, 'verify', { code: next }).status, 200);
  assert.equal(f.request(owner, 'create', approval).status, 404);
  assert.equal(f.request(reader, 'open', { link }).status, 404);
  assert.equal(f.request(owner, 'create', { ...approval, membership: 'fern-2' }).status, 200);
});

test('expired practice status blocks access and the owner receives a generic notice', t => {
  const f = fixture(t);
  const owner = f.login(f.owner);
  const reader = f.login(f.reader);
  const { link } = f.request(owner, 'create', approval).body;
  f.directory.get('sam').until = 100;
  f.advance(100);
  assert.equal(f.request(reader, 'open', { link }).status, 404);
  const notice = f.request(owner, 'inbox', {}).body.notices[0];
  assert.equal(notice.kind, 'membership-ended');
  assert.deepEqual(Object.keys(notice).sort(), ['at', 'id', 'kind']);
});

test('the latest unread notice persists, is private and cannot be cleared by a stale acknowledgement', t => {
  const f = fixture(t);
  const owner = f.login(f.owner);
  const reader = f.login(f.reader);
  const { link } = f.request(owner, 'create', approval).body;
  for (const action of ['consent', 'inbox', 'alerts', 'ack']) {
    const body = { consent: { link }, inbox: {}, alerts: { link, enabled: false }, ack: { id: 'x' } };
    assert.equal(f.request(reader, action, body[action]).status, 404);
  }
  assert.equal(f.request(reader, 'open', { link }).status, 200);
  const first = f.request(owner, 'inbox', {}).body.notices[0];
  assert.equal(first.kind, 'opened');
  f.advance(50);
  f.request(reader, 'open', { link });
  f.restart();
  const fresh = f.login(f.owner);
  assert.equal(f.request(fresh, 'ack', { id: first.id }).status, 404);
  const notices = f.request(fresh, 'inbox', {}).body.notices;
  assert.equal(notices.length, 1);
  assert.equal(notices[0].at, 50);
  assert.equal(f.request(fresh, 'ack', { id: notices[0].id }).status, 200);
  assert.equal(f.request(fresh, 'inbox', {}).body.notices.length, 0);
});

test('consent binds purpose and practice, and muted notifications preserve history', t => {
  const f = fixture(t);
  const owner = f.login(f.owner);
  const reader = f.login(f.reader);
  assert.equal(f.request(owner, 'create', { ...approval, purpose: 'other' }).status, 400);
  assert.equal(f.request(owner, 'create', { ...approval, alerts: 1 }).status, 400);
  const { link } = f.request(owner, 'create', { ...approval, alerts: false }).body;
  assert.equal(f.request(reader, 'open', { link }).status, 200);
  assert.equal(f.request(owner, 'inbox', {}).body.notices.length, 0);
  assert.deepEqual(f.request(owner, 'history', { link }).body.events, ['approved', 'opened']);
  assert.equal(f.request(owner, 'consent', { link }).body.alerts, false);
});

test('expired codes, unregistered people, shared inboxes and client claims cannot establish identity', t => {
  const f = fixture(t);
  const practitioner = f.login(f.reader);
  const owner = f.login(f.owner);
  const code = randomBytes(32).toString('hex');
  const person = f.directory.get('sam');
  person.digest = proofDigest(code);
  const original = { ...person };
  for (const invalid of [{ codeUntil: 0 }, { registered: false }, { type: 'mailbox' }, { until: 0 }]) {
    f.directory.set('sam', { ...original, ...invalid });
    assert.equal(f.request(practitioner, 'verify', { code }).status, 404);
  }
  f.directory.set('sam', original);
  assert.equal(f.request(owner, 'verify', { code }).status, 404);
  assert.equal(f.request(practitioner, 'verify', { code, verified: true }).status, 404);
  assert.equal(f.request(practitioner, 'verify', { code }).status, 200);
  f.restart();
  assert.equal(f.request(f.login(f.reader), 'verify', { code }).status, 404);
});
