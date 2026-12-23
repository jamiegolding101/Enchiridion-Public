import { createCipheriv, createDecipheriv, randomBytes } from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';
import { closeSync, openSync } from 'node:fs';

const format = Buffer.from('enchiridion-sharing-trial-v1');

// SQLite commits one encrypted snapshot at a time. Even its rollback journal
// sees only ciphertext. The caller supplies a separate 32-byte key on each boot.
export function openVault(path, key, initialState) {
  if (!Buffer.isBuffer(key) || key.length !== 32) throw new Error('Invalid vault key');
  const creating = initialState !== undefined;
  // Refuse to overwrite an existing vault or silently recreate a missing one.
  if (creating) closeSync(openSync(path, 'wx', 0o600));
  else closeSync(openSync(path, 'r+'));
  const database = new DatabaseSync(path);

  function save(state) {
    const nonce = randomBytes(12);
    const cipher = createCipheriv('aes-256-gcm', key, nonce);
    cipher.setAAD(format);
    const encrypted = Buffer.concat([cipher.update(JSON.stringify(state), 'utf8'), cipher.final()]);
    database.prepare('INSERT OR REPLACE INTO vault VALUES (1, ?, ?, ?)')
      .run(nonce, encrypted, cipher.getAuthTag());
  }

  function read() {
    const row = database.prepare('SELECT * FROM vault WHERE id = 1').get();
    if (!row) throw new Error('Missing vault record');
    const decipher = createDecipheriv('aes-256-gcm', key, row.nonce);
    decipher.setAAD(format);
    decipher.setAuthTag(row.tag);
    // Verify authenticity before parsing or returning any data.
    const plain = Buffer.concat([decipher.update(row.encrypted), decipher.final()]);
    return JSON.parse(plain.toString('utf8'));
  }

  try {
    database.exec('PRAGMA synchronous = FULL');
    if (creating) {
      database.exec('CREATE TABLE vault (id INTEGER PRIMARY KEY, nonce BLOB, encrypted BLOB, tag BLOB)');
      save(initialState);
    } else {
      read();
    }
  } catch (error) {
    database.close();
    throw error;
  }

  function update(change) {
    database.exec('BEGIN IMMEDIATE');
    try {
      const state = read();
      const result = change(state);
      save(state);
      database.exec('COMMIT');
      return result;
    } catch (error) {
      database.exec('ROLLBACK');
      throw error;
    }
  }

  // Offline maintenance reads a verified snapshot without writing to the source.
  return { read, update, close: () => database.close() };
}
