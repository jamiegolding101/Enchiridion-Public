// Offline operations only. Stop the service before moving between databases.
// These functions create new files. The operator switches paths only after verification.
import { randomBytes } from 'node:crypto';
import { isDeepStrictEqual } from 'node:util';
import { openVault } from './vault.mjs';
import { resetRestoredAccounts } from './accounts.mjs';
import { createProtectedKey, loadProtectedKey } from './windows-key.mjs';

function readSnapshot(path, key) {
  const vault = openVault(path, key);
  try {
    return vault.read();
  } finally {
    vault.close();
  }
}

function readProtected(source) {
  const key = loadProtectedKey(source.keyId);
  try {
    return readSnapshot(source.path, key);
  } finally {
    key.fill(0);
  }
}

// Close and reopen the encrypted copy before trusting it. The source is untouched
// on failure, including a full disk, an incorrect key or an existing destination.
function writeVerified(path, key, snapshot) {
  const copy = openVault(path, key, snapshot);
  copy.close();
  if (!isDeepStrictEqual(readSnapshot(path, key), snapshot))
    throw new Error('Encrypted copy did not verify');
}

function install(snapshot, destination) {
  createProtectedKey(destination.keyId);
  const key = loadProtectedKey(destination.keyId);
  try {
    writeVerified(destination.path, key, snapshot);
  } finally {
    key.fill(0);
  }
  if (!isDeepStrictEqual(readProtected(destination), snapshot))
    throw new Error('Could not reopen the installed vault');
}

export function rotateKey(source, destination) {
  install(readProtected(source), destination);
}

// The returned random key belongs to this backup only. Keep it in a different
// location from the file and never give it to an Android account holder.
export function createDisasterBackup(source, backupPath) {
  const snapshot = readProtected(source);
  const recoveryKey = randomBytes(32);
  try {
    writeVerified(backupPath, recoveryKey, snapshot);
    return recoveryKey;
  } catch (error) {
    recoveryKey.fill(0);
    throw error;
  }
}

export function restoreDisasterBackup(backupPath, recoveryKey, destination) {
  const snapshot = readSnapshot(backupPath, recoveryKey);
  // A backup may predate a revocation. Never silently reactivate a sharing link.
  for (const [, grant] of snapshot.grants) {
    if (!grant.ended) {
      grant.ended = true;
      grant.events.push('restore-closed');
      delete grant.report;
    }
  }
  const kits = resetRestoredAccounts(snapshot);
  install(snapshot, destination);
  return kits;
}
