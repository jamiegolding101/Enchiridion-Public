import { createHash, timingSafeEqual } from 'node:crypto';

// The fictional practice issues a separate, random code to a named individual.
// The service receives its digest, never a verification flag from Android.
export const proofDigest = code => createHash('sha256').update(code).digest('hex');

function eligible(record, time) {
  return record?.type === 'individual' && record.registered === true
    && record.practice && record.registration && record.membership && record.name
    && Number.isSafeInteger(record.until) && record.until > time;
}

export function verifyPractitioner(account, directory, body, time) {
  const record = directory.get(account.id);
  const denied = { status: 404, body: { error: 'Unavailable' } };
  if (account.role !== 'practitioner' || !eligible(record, time)
      || typeof body?.code !== 'string' || Object.keys(body).length !== 1
      || !/^[0-9a-f]{64}$/.test(body.code) || !/^[0-9a-f]{64}$/.test(record.digest)
      || record.codeUntil <= time || !Number.isSafeInteger(record.codeUntil)) return denied;
  const used = account.usedProofs ??= [];
  if (used.includes(record.digest) || !timingSafeEqual(Buffer.from(proofDigest(body.code), 'hex'),
      Buffer.from(record.digest, 'hex'))) return denied;
  used.push(record.digest);
  account.verifiedPractice = {
    registration: record.registration, membership: record.membership,
    name: record.name, practice: record.practice, until: record.until
  };
  return { status: 200, body: { verified: true, name: record.name, practice: record.practice } };
}

// Recheck current membership even for previously verified practitioners.
// A temporary directory outage pauses access. Leaving and rejoining changes the membership ID.
export function verifiedDirectory(accounts, directory, time) {
  return {
    get(id) {
      const record = directory.get(id);
      if (!record) return undefined;
      const account = accounts.find(item => item.id === id && item.role === 'practitioner');
      const proof = account?.verifiedPractice;
      const verified = Boolean(proof && eligible(record, time) && proof.until > time
        && ['membership', 'practice', 'name', 'registration'].every(field => proof[field] === record[field]));
      if (!verified && account) delete account.verifiedPractice;
      return { ...record, verified };
    }
  };
}
