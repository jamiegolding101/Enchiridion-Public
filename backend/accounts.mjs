import { randomBytes, scryptSync, timingSafeEqual } from 'node:crypto';
import { openVault } from './vault.mjs';
import { createSharing } from './sharing.mjs';

const denied = () => ({ status: 401, body: { error: 'Unavailable' } });
const minute = 60000;

// This single-user test server deliberately serialises password checks.
// A public service would need bounded workers and additional traffic controls.
function passwordHash(password, salt) {
  return scryptSync(password, salt, 32, { N: 32768, r: 8, p: 3, maxmem: 64 * 1024 * 1024 });
}

// Only the trusted local operator provisions accounts. There is no public role selector.
function provision(accounts) {
  const records = [];
  for (const { id, role, password } of accounts) {
    if (!/^[a-zA-Z0-9-]{1,64}$/.test(id) || records.some(record => record.id === id)
        || !['owner', 'practitioner'].includes(role) || typeof password !== 'string'
        || password.length < 16 || password.length > 256) throw new Error('Invalid trial account');
    const salt = randomBytes(16).toString('hex');
    records.push({ id, role, salt, hash: passwordHash(password, salt).toString('hex'), failures: [] });
  }
  return { accounts: records, grants: [], latest: 0, unknownFailures: [] };
}

export function accountService({ path, key, accounts, directory, now = Date.now }) {
  const vault = openVault(path, key, accounts ? provision(accounts) : undefined);
  const sessions = new Map();

  function login(body) {
    if (!body || typeof body.id !== 'string' || typeof body.password !== 'string'
        || body.password.length > 256 || Object.keys(body).length !== 2) return denied();
    const identity = vault.update(state => {
      const time = state.latest = Math.max(state.latest, now());
      const account = state.accounts.find(record => record.id === body.id);
      const failures = account?.failures ?? state.unknownFailures;
      while (failures.length && failures[0] <= time - minute) failures.shift();
      if (failures.length >= 5) return null;

      // Do the same password work for an unknown account and a wrong password.
      const candidate = passwordHash(body.password, account?.salt ?? '0'.repeat(32));
      const expected = account ? Buffer.from(account.hash, 'hex') : Buffer.alloc(32);
      if (!timingSafeEqual(candidate, expected) || !account) {
        failures.push(time);
        return null;
      }
      failures.length = 0;
      return { id: account.id, role: account.role, expires: time + 15 * minute };
    });
    if (!identity) return denied();
    const token = randomBytes(32).toString('hex');
    sessions.set(token, identity);
    return { status: 200, body: { token } };
  }

  function handle(token, action, body) {
    if (action === 'login') return login(body);
    const actor = sessions.get(token);
    if (!actor) return denied();
    if (action === 'logout') {
      sessions.delete(token);
      return { status: 200, body: { ended: true } };
    }
    // Read the latest approved copy, decide access and commit history as one transaction.
    return vault.update(state => {
      state.latest = Math.max(state.latest, now());
      if (actor.expires <= state.latest) {
        sessions.delete(token);
        return denied();
      }
      const grants = new Map(state.grants);
      const share = createSharing({ sessions, directory, grants, clock: state, now: () => state.latest });
      const result = share(token, action, body);
      state.grants = [...grants];
      return result;
    });
  }

  return { handle, close() { sessions.clear(); vault.close(); } };
}
