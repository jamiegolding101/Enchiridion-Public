import test from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { readFileSync, unlinkSync, writeFileSync } from 'node:fs';
import { createProtectedKey, loadProtectedKey, protectedKeyPath } from './windows-key.mjs';

test('Windows protects the trial key and refuses missing, damaged and duplicate keys',
  { skip: process.platform !== 'win32' }, t => {
    const id = randomBytes(16).toString('hex');
    const path = protectedKeyPath(id);
    assert.throws(() => loadProtectedKey(id));
    createProtectedKey(id);
    t.after(() => unlinkSync(path));
    const first = loadProtectedKey(id);
    const file = readFileSync(path);
    assert.equal(file.includes(first), false);
    assert.throws(() => createProtectedKey(id));
    const second = loadProtectedKey(id);
    assert.ok(first.equals(second));
    first.fill(0);
    second.fill(0);
    file[file.length - 1] ^= 1;
    writeFileSync(path, file);
    assert.throws(() => loadProtectedKey(id));
    assert.ok(readFileSync(path).equals(file));
  });
