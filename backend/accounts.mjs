import { verifiedDirectory, verifyPractitioner } from './practitioners.mjs';
import { createHash, randomBytes, scryptSync, timingSafeEqual } from 'node:crypto';
import { openVault } from './vault.mjs';
import { createSharing } from './sharing.mjs';

const denied = () => ({ status: 401, body: { error: 'Unavailable' } });
const minute = 60000;

// This single-user test server deliberately serialises password checks.
// A public service would need bounded workers and additional traffic controls.
function passwordHash(password, salt) {
  return scryptSync(password, salt, 32, { N: 32768, r: 8, p: 3, maxmem: 64 * 1024 * 1024 });
}

// Recovery codes are random 256-bit secrets issued separately from the password.
// Store only a digest, so a stored record cannot itself be submitted as the code.
const codeDigest = code => createHash('sha256').update(code).digest('hex');
const validCode = code => typeof code === 'string' && /^[0-9a-f]{64}$/.test(code);

function limited(failures, time) {
  while (failures.length && failures[0] <= time - minute) failures.shift();
  return failures.length >= 5;
}

// Only the trusted local operator provisions accounts. There is no public role selector.
function provision(accounts) {
  const records = [];
  const issued = new Set();
  for (const { id, role, password, recoveryCodes = [] } of accounts) {
    if (!Array.isArray(recoveryCodes)) throw new Error('Invalid recovery codes');
    for (const code of recoveryCodes) {
      if (!validCode(code) || issued.has(code) || code === password) throw new Error('Invalid recovery code');
      issued.add(code);
    }
    if (!/^[a-zA-Z0-9-]{1,64}$/.test(id) || records.some(record => record.id === id)
        || !['owner', 'practitioner'].includes(role) || typeof password !== 'string'
        || password.length < 16 || password.length > 256) throw new Error('Invalid trial account');
    const salt = randomBytes(16).toString('hex');
    records.push({
      id, role, salt, hash: passwordHash(password, salt).toString('hex'), failures: [],
      recoveryHashes: recoveryCodes.map(codeDigest), recoveryFailures: [], generation: 0
    });
  }
  return { accounts: records, grants: [], latest: 0, unknownFailures: [] };
}

// A disaster snapshot may contain a password or recovery code that was retired
// after the snapshot. Issue fresh fictional credentials before reopening service.
export function resetRestoredAccounts(state) {
  const kits = state.accounts.map(({ id, role }) => ({
    id, role, password: randomBytes(32).toString('hex'),
    recoveryCodes: [randomBytes(32).toString('hex'), randomBytes(32).toString('hex')]
  }));
  const replacements = provision(kits).accounts;
  replacements.forEach((account, index) => {
    account.usedProofs = state.accounts[index].usedProofs ?? [];
    account.generation = (state.accounts[index].generation ?? 0) + 1;
  });
  state.accounts = replacements;
  return kits;
}

export function accountService({ path, key, accounts, directory, now = Date.now, fern }) {
  const vault = openVault(path, key, accounts ? provision(accounts) : undefined);
  const sessions = new Map();

  function login(body) {
    if (!body || typeof body.id !== 'string' || typeof body.password !== 'string'
        || body.password.length > 256 || Object.keys(body).length !== 2) return denied();
    const identity = vault.update(state => {
      const time = state.latest = Math.max(state.latest, now());
      const account = state.accounts.find(record => record.id === body.id);
      const failures = account?.failures ?? state.unknownFailures;
      if (limited(failures, time)) return null;

      // Do the same password work for an unknown account and a wrong password.
      const candidate = passwordHash(body.password, account?.salt ?? '0'.repeat(32));
      const expected = account ? Buffer.from(account.hash, 'hex') : Buffer.alloc(32);
      if (!timingSafeEqual(candidate, expected) || !account) {
        failures.push(time);
        return null;
      }
      failures.length = 0;
      // Only the temporary fictional Wi-Fi practice lasts for the appointment.
      const expires = fern?.wifi ? fern.deadline : time + 15 * minute;
      return { id: account.id, role: account.role, generation: account.generation, expires };
    });
    if (!identity) return denied();
    const token = randomBytes(32).toString('hex');
    sessions.set(token, identity);
    return { status: 200, body: { token } };
  }

  function recover(body) {
    if (!body || typeof body.id !== 'string' || !validCode(body.code)
        || typeof body.newPassword !== 'string' || body.newPassword.length < 16
        || body.newPassword.length > 256 || Object.keys(body).length !== 3) return denied();

    const changed = vault.update(state => {
      const time = state.latest = Math.max(state.latest, now());
      const account = state.accounts.find(record => record.id === body.id);
      const failures = account?.recoveryFailures ?? (state.unknownRecoveryFailures ??= []);
      if (limited(failures, time)) return false;
      const hashes = account?.recoveryHashes ?? [];
      const digest = Buffer.from(codeDigest(body.code), 'hex');
      const index = hashes.findIndex(hash => timingSafeEqual(digest, Buffer.from(hash, 'hex')));
      if (index < 0) {
        failures.push(time);
        return false;
      }

      // Consume the code, reset the password and invalidate every previous session
      // together. A failed commit leaves the original credentials usable.
      if (hashes.includes(codeDigest(body.newPassword)) ||
          timingSafeEqual(passwordHash(body.newPassword, account.salt), Buffer.from(account.hash, 'hex')))
        return false;
      hashes.splice(index, 1);
      account.salt = randomBytes(16).toString('hex');
      account.hash = passwordHash(body.newPassword, account.salt).toString('hex');
      account.generation++;
      delete account.verifiedPractice;
      account.failures = [];
      account.recoveryFailures = [];
      return true;
    });
    if (!changed) return denied();
    for (const [token, actor] of sessions) {
      if (actor.id === body.id) sessions.delete(token);
    }
    return { status: 200, body: { recovered: true } };
  }

  function handle(token, action, body) {
    if (action === 'recover') return recover(body);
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
      // Check the stored generation too, in case a different process reset this account.
      const current = state.accounts.find(record => record.id === actor.id);
      if (!current || actor.generation !== current.generation || actor.expires <= state.latest) {
        sessions.delete(token);
        return denied();
      }
      if (action === 'verify') return verifyPractitioner(current, directory, body, state.latest);
      const verified = verifiedDirectory(state.accounts, directory, state.latest);
      const grants = new Map(state.grants);
      const share = createSharing({ sessions, directory: verified, grants, clock: state, now: () => state.latest, fern });
      const result = share(token, action, body);
      state.grants = [...grants];
      return result;
    });
  }

  return { handle, close() { sessions.clear(); vault.close(); } };
}
