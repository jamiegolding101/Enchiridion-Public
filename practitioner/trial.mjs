// From the project root, run node practitioner/trial.mjs [--check] [A069|T450H].
import { execFile } from 'node:child_process';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { once } from 'node:events';
import { setTimeout as sleep } from 'node:timers/promises';
import { promisify } from 'node:util';
import { adb, apk, findPhone, packageName, trialCertificate } from '../backend/usb.mjs';
import { sharingServer } from '../backend/sharing.mjs';
import { examples, startPractice, inboxServer, port } from './service.mjs';

const check = process.argv.includes('--check');
const questionOnly = process.argv.includes('--question-only');
if (questionOnly && !check) throw new Error('Question-only automation requires --check.');
const models = new Map([['A069', 'maya'], ['T450H', 'noah']]);
const selected = process.argv.slice(2).filter(arg => !['--check','--question-only'].includes(arg));
if (selected.length > 1 || (selected.length && !models.has(selected[0]))) throw new Error('Choose A069 or T450H.');
const phones = (selected.length ? selected : [...models.keys()]).map(findPhone);
const local = 'http://127.0.0.1:' + port;
const routes = [];
const running = new Set();
const expectedBuild = createHash('sha256').update(readFileSync(apk)).digest('hex');

// Avoid reinstalling the same test APK every time someone starts another round.
// Match its actual bytes because different development builds can share a version.
function hasCurrentBuild(phone) {
  const match = phone.command(['shell', 'pm', 'list', 'packages', packageName]).toString().trim();
  if (match !== 'package:' + packageName) return false;
  const path = phone.command(['shell', 'pm', 'path', packageName]).toString().trim().replace(/^package:/, '');
  if (!/^\/data\/app\/[a-zA-Z0-9_~=.\/-]+\/base\.apk$/.test(path)) return false;
  const digest = phone.command(['shell', 'sha256sum', path]).toString().split(/\s/)[0];
  return digest === expectedBuild;
}

function prepare(phone, socket) {
  if (!hasCurrentBuild(phone)) {
    const result = phone.command(['install', '-r', apk]).toString();
    if (!result.includes('Success') || !hasCurrentBuild(phone))
      throw new Error('Could not verify the isolated app on ' + phone.model);
  }
  phone.command(['reverse', '--no-rebind', socket, socket]);
  routes.push(phone);
  console.log(phone.model, 'verified for', examples.get(models.get(phone.model)).name);
}

async function runPhone(phone, trial) {
  // The app consumes this private, one-use input before showing any controls.
  const input = JSON.stringify({ ...trial, account: practice.owners.get(models.get(phone.model)), check, questionOnly });
  const echoed = phone.command(['shell', '-T', 'run-as', packageName, 'tee', 'trial.json'], {input});
  if (echoed.toString() !== input) throw new Error('Incomplete trial setup');
  running.add(phone);
  const { stdout } = await promisify(execFile)(adb, ['-s', phone.serial, 'shell', 'am', 'instrument',
    '-w', '-e', 'phase', 'fern', packageName + '/au.equinoxsolstice.enchiridion.dev.LiveChecks'],
    { windowsHide: true, timeout: check ? 95000 : 780000 });
  running.delete(phone);
  if (!stdout.includes('checks=Passed Fern trial') || !stdout.includes('INSTRUMENTATION_CODE: -1')) {
    const detail = stdout.match(/Fern trial failed: \w+|AssertionError: [A-Za-z ]+|[A-Za-z]+Exception/)?.[0];
    throw new Error(phone.model + ' could not complete the trial. ' + (detail || 'Check the phone.'));
  }
  console.log(phone.model, check ? 'confirmed approval, opening and withdrawal on Android' : 'finished');
}

// Exercise the exact same HTTP requests as the browser, with no access to the vault.
async function checkInbox() {
  let token;
  async function post(action, body = {}, expected = 200) {
    const headers = { Origin: local, 'Content-Type': 'application/json' };
    if (token) headers.Authorization = 'Bearer ' + token;
    const response = await fetch(local + '/' + action, {method:'POST', headers, body:JSON.stringify(body)});
    if (response.status !== expected || response.headers.get('cache-control') !== 'no-store')
      throw new Error('Unexpected portal response for ' + action);
    return response.json();
  }
  await post('list', {}, 403);
  token = (await post('pair', {code:practice.pairCode})).token;
  await post('pair', {code:practice.pairCode}, 403);
  async function waitForCount(count) {
    for (let i = 0; i < 150; i++) {
      const {rows} = await post('list');
      if (rows.length === count) return rows;
      await sleep(250);
    }
    throw new Error('Timed out waiting for ' + count + ' reports');
  }
  const rows = await waitForCount(phones.length);
  for (const phone of phones) {
    const example = examples.get(models.get(phone.model));
    const row = rows.find(item => item.name === example.name);
    if (!row || row.report || row.link) throw new Error('Wrong inbox metadata');
    const copy = await post('open', {id:row.id});
    if (copy.report !== example.copies[questionOnly ? 0 : 1]) throw new Error('Unexpected Android report');
    console.log(phone.model, questionOnly ? 'question only' : 'seven-day copy', 'matched at Fern Practice');
  }
  await waitForCount(0);
  for (const row of rows) await post('open', {id:row.id}, 404);
  console.log('Inbox empty after withdrawal. All old report opens denied.');
}

const {certificate, tls} = trialCertificate();
const practice = startPractice();
const android = sharingServer(tls, practice.phone);
let signalEnd;
const ended = new Promise(resolve => { signalEnd = resolve; });
const inbox = inboxServer(practice, signalEnd);
const timer = setTimeout(signalEnd, practice.deadline - Date.now());
process.once('SIGINT', signalEnd);
process.once('SIGTERM', signalEnd);
let socket;
try {
  inbox.listen(port, '127.0.0.1');
  await once(inbox, 'listening');
  android.listen(0, '127.0.0.1');
  await once(android, 'listening');
  socket = 'tcp:' + android.address().port;
  for (const phone of phones) prepare(phone, socket);
  const trial = {certificate, port:android.address().port, deadline:practice.deadline, pairCode:practice.pairCode};
  const tasks = phones.map(phone => runPhone(phone, trial));
  if (check) tasks.push(checkInbox());
  else console.log('Open', local, 'and enter the eight digits shown on either phone. Keep the phones connected.');
  const completed = await Promise.race([Promise.all(tasks), ended]);
  if (!completed && check) throw new Error('Trial stopped before all checks finished');
} finally {
  clearTimeout(timer);
  for (const server of [inbox, android]) {
    server.close();
    server.closeAllConnections();
  }
  for (const phone of routes) {
    try {
      if (running.has(phone)) phone.command(['shell', 'am', 'force-stop', packageName]);
      // Only this trial's temporary input in the isolated application.
      phone.command(['shell', 'run-as', packageName, 'rm', '-f', 'trial.json']);
    } catch {
      console.error('Check the isolated test app on', phone.model);
      process.exitCode = 1;
    }
    try {
      phone.command(['reverse', '--remove', socket]);
      console.log('Removed trial USB route on', phone.model);
    } catch {
      console.error('Check USB route on', phone.model, socket);
      process.exitCode = 1;
    }
  }
  practice.close();
  console.log('Closed Fern Practice and removed the temporary encrypted database.');
}
