import test from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { existsSync, mkdtempSync, readFileSync, rmdirSync, unlinkSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { createProtectedKey, loadProtectedKey, protectedKeyPath } from './windows-key.mjs';
import { createDisasterBackup, restoreDisasterBackup, rotateKey } from './maintenance.mjs';
import { openVault } from './vault.mjs';

function fixture(t) {
  const folder = mkdtempSync(join(tmpdir(), 'sharing-maintenance-'));
  const backup = join(folder, 'backup.sqlite');
  const locations = [];
  function location() {
    const keyId = randomBytes(16).toString('hex');
    const item = { keyId, path: join(folder, keyId + '.sqlite') };
    locations.push(item);
    return item;
  }
  t.after(() => {
    for (const item of locations) {
      for (const file of [item.path, protectedKeyPath(item.keyId)]) {
        if (existsSync(file)) unlinkSync(file);
      }
    }
    if (existsSync(backup)) unlinkSync(backup);
    rmdirSync(folder);
  });
  const source = location();
  createProtectedKey(source.keyId);
  const key = loadProtectedKey(source.keyId);
  const snapshot = {
    accounts: [{ id: 'test', role: 'owner', generation: 3, hash: 'fictional', recoveryHashes: [] }],
    grants: [['sample', { ended: false, events: ['approved'], report: 'Fictional sample' }],
      ['ended', { ended: true, events: ['approved', 'revoked'] }]],
    latest: 1234, unknownFailures: []
  };
  openVault(source.path, key, snapshot).close();
  return { source, snapshot, backup, location, key };
}

const windows = { skip: process.platform !== 'win32' };
test('rotation preserves state, rejects the retired key and leaves the source available until cutover', windows, t => {
  const { source, snapshot, location, key } = fixture(t);
  const original = readFileSync(source.path);
  const next = location();
  rotateKey(source, next);
  assert.throws(() => openVault(next.path, key));
  const verified = openVault(next.path, loadProtectedKey(next.keyId));
  assert.deepEqual(verified.read(), snapshot);
  verified.close();
  assert.throws(() => rotateKey(source, next));
  assert.ok(readFileSync(source.path).equals(original));
});

test('restore works without the original key, closes active access and replaces credentials', windows, t => {
  const { source, backup, location, key } = fixture(t);
  const recovery = createDisasterBackup(source, backup);
  assert.ok(!readFileSync(backup).includes('Fictional sample'));
  unlinkSync(source.path);
  unlinkSync(protectedKeyPath(source.keyId));
  const next = location();
  assert.throws(() => restoreDisasterBackup(backup, key, next));
  assert.equal(existsSync(next.path), false);
  const kits = restoreDisasterBackup(backup, recovery, next);
  assert.equal(kits.length, 1);
  const database = openVault(next.path, loadProtectedKey(next.keyId));
  const state = database.read();
  database.close();
  assert.equal(state.accounts[0].generation, 4);
  assert.notEqual(state.accounts[0].hash, 'fictional');
  assert.equal(state.grants[0][1].ended, true);
  assert.equal(state.grants[0][1].report, undefined);
  assert.deepEqual(state.grants[1][1].events, ['approved', 'revoked']);
  assert.throws(() => openVault(next.path, recovery));
});

test('a damaged backup cannot replace a working database or create a new key', windows, t => {
  const { source, backup, location } = fixture(t);
  const recovery = createDisasterBackup(source, backup);
  const original = readFileSync(source.path);
  writeFileSync(backup, Buffer.from('damaged fictional file'));
  const next = location();
  assert.throws(() => restoreDisasterBackup(backup, recovery, next));
  assert.equal(existsSync(protectedKeyPath(next.keyId)), false);
  assert.ok(readFileSync(source.path).equals(original));
});
