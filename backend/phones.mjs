// Run from the repository root after Build-Android.ps1 -BackendQA.
import { execFile, spawnSync, fork } from 'node:child_process';
import { randomBytes } from 'node:crypto';
import { once } from 'node:events';
import { mkdtempSync, readFileSync, unlinkSync, rmdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { promisify } from 'node:util';
import { existsSync } from 'node:fs';
import { createProtectedKey, protectedKeyPath } from './windows-key.mjs';

const adb = join(process.env.ANDROID_HOME || join(process.env.LOCALAPPDATA, 'Android', 'Sdk'),
  'platform-tools', 'adb.exe');
const packageName = 'au.equinoxsolstice.enchiridion.backend.journalqa';
const apk = 'build/android-backendqa/enchiridion-backendqa.apk';
const secret = () => randomBytes(32).toString('hex');

function run(program, args, options = {}) {
  const result = spawnSync(program, args, { windowsHide: true, timeout: 60000, ...options });
  if (result.status !== 0) throw new Error('Tool failed during ' + args[0] + ' / ' + (args[2] || 'setup'));
  return result.stdout;
}

// Create one temporary certificate. Neither phone installs it as a system certificate.
function trialCertificate() {
  const keytool = join(process.env.TRIAL_JDK || 'C:/Program Files/Android/Android Studio/jbr', 'bin', 'keytool.exe');
  const folder = mkdtempSync(join(tmpdir(), 'enchiridion-'));
  const file = join(folder, 'trial.p12');
  const passphrase = secret();
  const options = { env: { ...process.env, TRIAL_PASSWORD: passphrase } };
  const common = ['-alias', 'local', '-storetype', 'PKCS12', '-keystore', file, '-storepass:env', 'TRIAL_PASSWORD'];
  try {
    run(keytool, ['-genkeypair', ...common, '-keyalg', 'RSA', '-keysize', '2048', '-validity', '2',
      '-startdate', '-1H', '-dname', 'CN=localhost', '-ext', 'SAN=ip:127.0.0.1'], options);
    const certificate = run(keytool, ['-exportcert', ...common], options).toString('base64');
    return { certificate, tls: { pfx: readFileSync(file), passphrase } };
  } finally {
    try { unlinkSync(file); } catch (error) { if (error.code !== 'ENOENT') throw error; }
    rmdirSync(folder);
  }
}

function findPhone(model) {
  const rows = run(adb, ['devices', '-l']).toString().split(/\r?\n/);
  const matches = rows.filter(line => /^\S+\s+device\s/.test(line) && line.includes('model:' + model + ' '));
  if (matches.length !== 1) throw new Error('Connect one ' + model);
  const serial = matches[0].split(/\s/)[0];
  return { model, command: (args, options) => run(adb, ['-s', serial, ...args], options), serial };
}

const phones = ['A069', 'T450H'].map(findPhone);
const { certificate, tls } = trialCertificate();
// Keep the protected key outside the database folder. Each server unlocks it independently.
const folder = mkdtempSync(join(tmpdir(), 'enchiridion-accounts-'));
const path = join(folder, 'trial.sqlite');
const keyId = randomBytes(16).toString('hex');
const accounts = [
  ...phones.map(phone => ({ id: phone.model, role: 'owner', password: secret() })),
  { id: 'sam', role: 'practitioner', password: secret() },
  { id: 'colleague', role: 'practitioner', password: secret() }
];
// Simulate an offline recovery kit for each fictional user.
for (const account of accounts) account.recoveryCodes = [secret(), secret()];
let offset = 0;
let child;
let port = 0;

async function stopServer() {
  if (!child?.connected) return;
  const finished = once(child, 'exit');
  child.disconnect();
  const [code] = await finished;
  if (code !== 0) throw new Error('Server shutdown failed');
}

async function startServer() {
  await stopServer();
  child = fork(new URL('./trial-server.mjs', import.meta.url), [], {
    serialization: 'advanced', windowsHide: true
  });
  // Only the first boot receives passwords. Subsequent boots must use stored hashes.
  const ready = new Promise((resolve, reject) => {
    child.once('message', resolve);
    child.once('exit', () => reject(new Error('Server startup failed')));
    child.once('error', reject);
  });
  child.send({ path, keyId, accounts: port ? undefined : accounts, tls, port, offset });
  port = await ready;
  console.log('Trial process ready');
}

let socket;
const connected = [];

async function check(phone, actor, action, body, expected, events) {
  const wrongPassword = Boolean(actor?.wrongPassword);
  // Omit the field entirely for anonymous requests. JSON null is still a field on Android.
  const account = actor ? { id: actor.id, password: wrongPassword ? secret()
    : accounts.find(record => record.id === actor.id).password } : undefined;
  console.log(phone.model, action, actor?.id || 'anonymous', 'expect', expected);
  // Use stdin so credentials never appear in command arguments or test results.
  const input = JSON.stringify({ account, wrongPassword, certificate, port, action, body, expected, events });
  const echoed = phone.command(['shell', '-T', 'run-as', packageName, 'tee', 'trial.json'], { input });
  if (echoed.toString() !== input) throw new Error('Trial input transfer failed');
  // Keep the Node event loop free to answer the phone while instrumentation runs.
  const { stdout } = await promisify(execFile)(adb, ['-s', phone.serial, 'shell', 'am', 'instrument',
    '-w', '-e', 'phase', 'backend', packageName + '/au.equinoxsolstice.enchiridion.dev.LiveChecks'],
    { windowsHide: true, timeout: 30000 });
  if (!stdout.includes('checks=Passed backend') || !stdout.includes('INSTRUMENTATION_CODE: -1')) {
    const detail = stdout.match(/Unexpected HTTP status \d+|[A-Za-z]+Exception|Wrong access history|Trial message too large/);
    throw new Error('Phone check failed: ' + (detail?.[0] || 'instrumentation'));
  }
  const link = stdout.match(/link=(https:\S+)/)?.[1];
  if (expected === 200 && ['create', 'replace'].includes(action) && !link)
    throw new Error('Missing invitation');
  return { link };
}

async function exercise(sender, reader) {
  const owner = { role: 'owner', id: sender.model };
  const practitioner = { role: 'practitioner', id: 'sam' };
  const approval = { approved: true, hours: 1, recipient: 'sam', practice: 'fern' };
  await check(sender, { ...owner, wrongPassword: true }, 'history', {}, 401);
  const original = await check(sender, owner, 'create', approval, 200);
  await startServer();
  await check(reader, null, 'open', original, 401);
  await check(reader, { role: 'practitioner', id: 'colleague' }, 'open', original, 404);
  await check(reader, practitioner, 'open', original, 200);
  await check(reader, { role: 'owner', id: reader.model }, 'revoke', original, 404);
  // Use the other phone as a replacement device, then return to the original.
  const record = accounts.find(account => account.id === owner.id);
  const reset = { id: owner.id, code: record.recoveryCodes[0], newPassword: secret() };
  await check(reader, null, 'recover', { ...reset, code: secret() }, 401);
  await check(reader, owner, 'recover', reset, 200);
  record.password = reset.newPassword;
  await startServer();
  await check(sender, null, 'recover', { ...reset, newPassword: secret() }, 401);
  await check(sender, owner, 'history', original, 200, 'approved,opened');
  const replacement = await check(sender, owner, 'replace', original, 200);
  await startServer();
  await check(reader, practitioner, 'open', original, 404);
  await check(reader, practitioner, 'open', replacement, 200);
  await check(sender, owner, 'revoke', replacement, 200);
  await startServer();
  await check(reader, practitioner, 'open', replacement, 404);
  await check(sender, owner, 'history', replacement, 200, 'approved,opened,replaced,opened,revoked');
  const temporary = await check(sender, owner, 'create', approval, 200);
  offset += 3600000; // Only the server's fictional clock changes.
  await startServer();
  await check(reader, practitioner, 'open', temporary, 404);
  await check(sender, owner, 'history', temporary, 200, 'approved,expired');
  console.log('Passed', sender.model, 'to', reader.model);
}

let createdKey = false;
try {
  createProtectedKey(keyId);
  createdKey = true;
  await startServer();
  socket = 'tcp:' + port;
  for (const phone of phones) {
    const installed = phone.command(['install', '-r', apk]).toString();
    if (!installed.includes('Success')) throw new Error('Backend QA install failed');
    phone.command(['reverse', '--no-rebind', socket, socket]);
    connected.push(phone);
  }
  await exercise(phones[0], phones[1]);
  await exercise(phones[1], phones[0]);
} finally {

  for (const phone of connected) {
    try {
      phone.command(['reverse', '--remove', socket]);
      console.log('Removed USB route', phone.model);
    } catch {
      console.error('Check USB route', phone.model, socket);
      process.exitCode = 1;
    }
  }
  await stopServer();
  if (createdKey) unlinkSync(protectedKeyPath(keyId));
  if (existsSync(path)) unlinkSync(path);
  rmdirSync(folder);
  console.log('Removed fictional trial database and protected key');
}
