import { createServer } from 'node:http';
import { randomBytes, randomInt } from 'node:crypto';
import { mkdtempSync, readFileSync, unlinkSync, rmdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { accountService } from '../backend/accounts.mjs';
import { proofDigest } from '../backend/practitioners.mjs';
import { connectedPage } from './build.mjs';
import { createPreparation } from './preparation.mjs';

export const port = 49770;
const secret = () => randomBytes(32).toString('hex');

// This independent allowlist rejects arbitrary text, swapped reports and journal data.
// The Android app independently calculates the summary from its daily samples.
function patient(name, question, metric, expected) {
  const short = name + ' · Fictional appointment report\n' + question;
  const long = short + '\n\nSelected period: 2026-12-09 to 2026-12-15\nDaily averages · logged days only\n\n'
    + metric + '\nSelected: ' + expected + ' days\n\nUnreadable days skipped: 0'
    + '\nMissing logs are not zero. Different coverage can affect the averages. '
    + 'These are self-recorded observations, not clinical conclusions.';
  return { name, copies: [short, long] };
}

// Independent expected output. Reject any change to these values or any extra notes.
const question = 'Riley Hart · Fictional appointment report\nMy walks are getting longer. Why do some mornings still feel tiring?';
const trends = `Selected period: 2026-11-26 to 2026-12-23
Daily averages · logged days only
Comparison period: 2026-10-29 to 2026-11-25

Sleep
Selected: 7.25 hours · 24/28 days
Earlier: 6.25 hours · 24/28 days
Observed difference: +1 hours

Exercise
Selected: 35 min · 24/28 days
Earlier: 15 min · 24/28 days
Observed difference: +20 min

Mood
Selected: 3.5 / 5 · 28/28 days
Earlier: 2.5 / 5 · 28/28 days
Observed difference: +1 / 5

Energy
Selected: 6.5 / 10 · 28/28 days
Earlier: 4.5 / 10 · 28/28 days
Observed difference: +2 / 10

Unreadable days skipped: 0 selected; 0 earlier.
Missing logs are not zero. Different coverage can affect the averages. These are self-recorded observations, not clinical conclusions.`;
export const examples = new Map([
  ['riley', {name:'Riley Hart', copies:[question,question + '\n\n' + trends]}],
  ['maya', patient('Maya Chen', 'Some mornings I still feel tired after a longer sleep. Can we look at those days together?', 'Sleep', '7 h · 6/7')],
  ['noah', patient('Noah Bell', 'I’d like to make more time for walks by the river.', 'Walking', '20 min · 5/7')]
]);

export function startPractice(now = Date.now, account = null, wifi = false) {
  let preparation;
  // Wi-Fi appointments allow 15 minutes for setup before a full hour.
  const deadline = now() + (wifi ? 75 : 12) * 60000;
  const key = randomBytes(32);
  const folder = mkdtempSync(join(tmpdir(), 'fern-trial-'));
  const file = join(folder, 'trial.sqlite');
  const pairCode = String(randomInt(10000000, 100000000));
  const proof = secret();
  const directory = new Map([['sam', {
    type: 'individual', name: 'Sam Reed', practice: 'fern', membership: 'fern-sam-1',
    registered: true, registration: 'fictional-01', until: deadline,
    digest: proofDigest(proof), codeUntil: deadline
  }]]);
  const sam = { id: 'sam', password: secret() };
  const owners = new Map([...examples.keys()].map(id => [id, { id, password: secret() }]));
  const accounts = [...owners.values()].map(owner => ({ ...owner, role: 'owner' }));
  accounts.push({ ...sam, role: 'practitioner' });
  const service = accountService({
    path: file, key, accounts, directory, now, fern: { deadline, patients: examples, wifi }
  });
  function close() {
    preparation?.close();
    service.close();
    key.fill(0);
    unlinkSync(file);
    rmdirSync(folder);
  }
  // This is simulated practitioner verification. The browser receives its own
  // session only after the single-use code displayed on a test phone matches.
  const initial = service.handle(null, 'login', sam).body.token;
  if (service.handle(initial, 'verify', { code: proof }).status !== 200) {
    close();
    throw new Error('Unable to verify the fictional practitioner');
  }
  service.handle(initial, 'logout', {});
  let paired;
  if (account) preparation = createPreparation(account, body => service.handle(paired,'chatWork',body), now);
  let attempts = 0;
  let stopped = false;
  const denied = {status: 403, body: {error: 'Unavailable'}};
  function web(action, token, body) {
    if (stopped || now() >= deadline || !body || typeof body !== 'object' || Array.isArray(body)) return denied;
    if (action === 'pair') {
      if (paired || attempts >= 5) return denied;
      attempts++;
      if (Object.keys(body).length !== 1 || body.code !== pairCode) return denied;
      paired = service.handle(null, 'login', sam).body.token;
      return paired ? {status: 200, body: {token: paired}} : denied;
    }
    if (!paired || paired !== token) return denied;
    if (action === 'chat' && preparation) return preparation.act(body);
    if (action === 'plan' || action === 'visit') return service.handle(paired,action,body);
    if (action === 'open') return service.handle(paired, 'readRow', body);
    if (action === 'list') {
      const result = service.handle(paired, 'available', body);
      if (result.status === 200) result.body.deadline = deadline;
      if (result.status === 200 && preparation) result.body.chatEnabled = true;
      return result;
    }
    if (action !== 'end' || Object.keys(body).length) return denied;
    stopped = true;
    preparation?.close();
    service.handle(paired, 'logout', {});
    return {status: 200, body: {ended: true}};
  }

  return { deadline, owners, pairCode, phone: service.handle, web, close };
}

// This small server is only for this computer. No third-party assets, cookies,
// cross-origin API requests, report URLs or site analytics are involved.
export function inboxServer(practice, stop) {
  const assets = new Map([['/', ['text/html', connectedPage(practice.wireless)]]]);
  for (const file of ['portal.css', 'inbox.css', 'inbox.js']) {
    const type = file.endsWith('.js') ? 'text/javascript' : 'text/css';
    assets.set('/' + file, [type, readFileSync(new URL(file, import.meta.url))]);
  }
  const server = createServer({ requestTimeout: 6000, headersTimeout: 5000 }, async (req, res) => {
    function send(status, body = {}, type = 'application/json') {
      res.writeHead(status, {
        'Content-Type': type + '; charset=utf-8', 'Cache-Control': 'no-store',
        'Referrer-Policy': 'no-referrer', 'X-Content-Type-Options': 'nosniff',
        'Content-Security-Policy': "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
        'Cross-Origin-Resource-Policy': 'same-origin', 'Connection': 'close'
      });
      res.end(type === 'application/json' ? JSON.stringify(body) : body);
    }
    const host = '127.0.0.1:' + server.address().port;
    if (req.headers.host !== host) return send(403);
    if (req.method === 'GET' && assets.has(req.url)) {
      const [type, data] = assets.get(req.url);
      return send(200, data, type);
    }
    const route = /^\/(pair|list|open|end|plan|visit|chat)$/.exec(req.url);
    if (!route || req.method !== 'POST' || req.headers.origin !== 'http://' + host
      || req.headers['content-type'] !== 'application/json') return send(403);
    try {
      const chunks = [];
      let length = 0;
      for await (const chunk of req) {
        length += chunk.length;
        if (length > 512) return send(413);
        chunks.push(chunk);
      }
      const token = /^Bearer ([a-f0-9]{64})$/.exec(req.headers.authorization || '')?.[1];
      const result = await practice.web(route[1], token, JSON.parse(Buffer.concat(chunks).toString()));
      if (route[1] === 'end' && result.status === 200) res.once('finish', stop);
      send(result.status, result.body);
    } catch {
      send(400);
    }
  });
  return server;
}
