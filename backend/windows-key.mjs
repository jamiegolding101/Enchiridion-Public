import { spawnSync } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

// The Windows Data Protection API (DPAPI) ties this file to the server user's
// Windows profile. A database file by itself cannot supply its own key.
export function protectedKeyPath(id) {
  if (!/^[a-f0-9]{32}$/.test(id)) throw new Error('Invalid trial key identifier');
  return join(process.env.LOCALAPPDATA, 'Enchiridion', 'TrialKeys', id + '.dpapi');
}

function windowsProtection(action, bytes) {
  const helper = fileURLToPath(new URL('./Protect-TrialKey.ps1', import.meta.url));
  // Use the same PowerShell 7 runtime as the build, without changing execution policies.
  const powershell = process.env.TRIAL_PWSH || join(process.env.ProgramFiles, 'PowerShell', '7', 'pwsh.exe');
  const result = spawnSync(powershell, ['-NoProfile', '-NonInteractive', '-File', helper, action], {
    input: bytes.toString('base64'), windowsHide: true, timeout: 15000
  });
  if (result.status !== 0 || !result.stdout.length) throw new Error('Windows key protection failed');
  const output = Buffer.from(result.stdout.toString('ascii'), 'base64');
  result.stdout.fill(0);
  return output;
}

export function createProtectedKey(id) {
  const path = protectedKeyPath(id);
  mkdirSync(join(process.env.LOCALAPPDATA, 'Enchiridion', 'TrialKeys'), { recursive: true });
  const key = randomBytes(32);
  try {
    const protectedBytes = windowsProtection('Protect', key);
    // Never replace a key, even if the database has moved or cannot be read.
    writeFileSync(path, protectedBytes, { flag: 'wx', mode: 0o600, flush: true });
  } finally {
    key.fill(0);
  }
}

export function loadProtectedKey(id) {
  // Missing or damaged key files must stop startup, never trigger regeneration.
  const key = windowsProtection('Unprotect', readFileSync(protectedKeyPath(id)));
  if (key.length !== 32) throw new Error('Invalid key length');
  return key;
}
