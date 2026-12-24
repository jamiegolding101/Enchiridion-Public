// Fictional local trial only. Never replace the running hub or print account details.
import {DatabaseSync, backup} from 'node:sqlite';
import {mkdirSync, mkdtempSync, copyFileSync, constants, unlinkSync, rmdirSync} from 'node:fs';
import {join} from 'node:path';
import {localStore} from './hub-store.mjs';

function inspectDatabase(database) {
  const result = database.prepare('PRAGMA integrity_check').get();
  if (result.integrity_check !== 'ok') throw new Error('Database integrity check failed.');
  const accounts = database.prepare('SELECT id, data FROM accounts').all();
  for (const {id, data} of accounts) {
    if (!id || JSON.parse(data).id !== id) throw new Error('Account reference mismatch.');
  }
  const events = database.prepare('SELECT count(*) AS total FROM history').get().total;
  return {accounts: accounts.length, events};
}

// Reopen a disposable copy with the same reader used at hub startup.
// No network listener is started, so even an old, revoked account cannot sign in here.
export function rehearseRestore(snapshot, folder) {
  const scratch = mkdtempSync(join(folder, 'check-'));
  const copy = join(scratch, 'rehearsal.sqlite');
  try {
    copyFileSync(snapshot, copy, constants.COPYFILE_EXCL);
    const database = new DatabaseSync(copy, {readOnly:true});
    let counts;
    try { counts = inspectDatabase(database); }
    finally { database.close(); }
    const store = localStore(scratch);
    try {
      if (store.rows.length !== counts.accounts) throw new Error('Restored count mismatch.');
      store.recent();
      return counts;
    } finally { store.close(); }
  } finally {
    try { unlinkSync(copy); } catch (error) { if (error.code !== 'ENOENT') throw error; }
    rmdirSync(scratch);
  }
}

export async function createBackup(folder) {
  // Opening read-only also prevents accidentally creating an empty source.
  const source = new DatabaseSync(join(folder, 'rehearsal.sqlite'), {readOnly:true});
  try {
    inspectDatabase(source);
    const destination = join(folder, 'backups');
    mkdirSync(destination, {recursive:true, mode:0o700});
    const stamp = new Date().toISOString().replaceAll(':','-');
    const unique = mkdtempSync(join(destination, stamp + '-'));
    const snapshot = join(unique, 'accounts.sqlite');
    // SQLite's backup API captures committed writes even if the hub is running.
    await backup(source, snapshot);
    const counts = rehearseRestore(snapshot, unique);
    return {snapshot, ...counts};
  } finally { source.close(); }
}

if (import.meta.main) {
  try {
    if (!process.env.LOCALAPPDATA) throw new Error('Missing local profile.');
    const folder = join(process.env.LOCALAPPDATA, 'Enchiridion', 'PractitionerHub');
    const result = await createBackup(folder);
    console.log('Backup and isolated restore check passed.');
    console.log(result.accounts, 'fictional accounts and', result.events, 'history entries.');
    console.log(result.snapshot);
    console.log('Keep this file private. Old snapshots can include accounts since revoked.');
  } catch {
    console.error('Backup unverified. Check that the local trial has been started and the drive is writable. Keep previous backups.');
    process.exitCode = 1;
  }
}
