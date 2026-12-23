import test from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';
import { mkdtempSync, readFileSync, unlinkSync, rmdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { accountService } from './accounts.mjs';
import { openVault } from './vault.mjs';

const approval = { approved: true, hours: 1, recipient: 'sam', practice: 'fern',
  report: 'Fictional Sam walked by the river.' };

function fixture(t) {
  const folder = mkdtempSync(join(tmpdir(), 'sharing-unit-'));
  const path = join(folder, 'test.sqlite');
  const key = randomBytes(32);
  const owner = { id: 'fictional-owner', password: randomBytes(24).toString('hex') };
  const reader = { id: 'sam', password: randomBytes(24).toString('hex') };
  const directory = new Map([['sam', { verified: true, type: 'individual', practice: 'fern' }]]);
  let time = 0;
  const options = { path, key, directory, now: () => time };
  let app = accountService({ ...options, accounts: [
    { ...owner, role: 'owner' }, { ...reader, role: 'practitioner' }
  ] });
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
    path, key, owner, reader, stop,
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
  for (const value of [approval.report, f.owner.id, f.owner.password, token, link])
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
