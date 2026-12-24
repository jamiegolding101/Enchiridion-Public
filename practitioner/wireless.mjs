// The inbox stays on loopback. Only an explicit phone code initiates an outbound
// connection, to one address on the same private Wi-Fi and one fixed port.
import { spawnSync } from 'node:child_process';
import { connect, isIPv4 } from 'node:net';
import { networkInterfaces } from 'node:os';
import { dirname, join } from 'node:path';
import { existsSync } from 'node:fs';
import { createSecureContext, TLSSocket } from 'node:tls';
import { fileURLToPath } from 'node:url';
import { startPractice } from './service.mjs';
import { practitionerAccount } from './chatgpt-account.mjs';

export function computerIdentity() {
  const system = join(process.env.ProgramFiles, 'PowerShell', '7', 'pwsh.exe');
  const bundled = join(dirname(process.execPath),'..','..','native','powershell','pwsh.exe');
  const shell = existsSync(system) ? system : bundled;
  if (!existsSync(shell)) throw new Error('Start with PowerShell 7 and Node 24 from the same development runtime.');
  const file = fileURLToPath(new URL('./Fern-Certificate.ps1', import.meta.url));
  const result = spawnSync(shell, ['-NoProfile', '-NonInteractive', '-File', file, '-ForServer'],
    {windowsHide:true, timeout:15000});
  if (result.status !== 0) throw new Error('Build the Fern owner app on this computer first.');
  try {
    return createSecureContext({pfx:result.stdout, passphrase:'', minVersion:'TLSv1.2'});
  } finally {
    result.stdout.fill(0);
  }
}

export function wifiAddress(interfaces = networkInterfaces()) {
  const candidates = Object.entries(interfaces)
    .filter(([name]) => /^(Wi-Fi|WiFi|Wireless Network Connection)( \d+)?$/i.test(name))
    .flatMap(([,entries]) => entries)
    .filter(item => item.family === 'IPv4' && item.netmask === '255.255.255.0' && !item.internal
      && /^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)/.test(item.address) && isIPv4(item.address));
  if (candidates.length !== 1) throw new Error('Connect this computer to one private Wi-Fi network with a /24 subnet.');
  return candidates[0].address;
}

export function destination(local, code) {
  if (typeof code !== 'string' || !/^\d{11}$/.test(code)) return;
  const number = Number(code.slice(0,3));
  const host = local.slice(0,local.lastIndexOf('.') + 1) + number;
  if (number > 0 && number < 255 && host !== local) return host;
}

// The phone never sees an account
// credential or an invitation address, and cannot supply a different recipient.
export function phoneSession(practice, id) {
  if (!practice.owners.has(id)) throw new Error('Unknown example');
  const login = practice.phone(null,'login',practice.owners.get(id));
  if (login.status !== 200) throw new Error('Trial unavailable');
  const token = login.body.token;
  function call(action, body) {
    const result = practice.phone(token, action, body);
    if (result.status !== 200) throw new Error('Action declined');
    return result.body;
  }
  let invitation, finished = false;
  const recipient = call('review', {recipient:'sam'});
  const {name, practice:site, membership, purpose} = recipient;
  function release() {
    if (finished) return;
    finished = true;
    if (invitation) practice.phone(token, 'revoke', invitation);
    practice.phone(token, 'logout', {});
  }
  function update(body) {
    if (finished || !body || typeof body !== 'object' || Date.now() >= practice.deadline)
      throw new Error('Session ended');
    const keys = Object.keys(body).sort().join(',');
    if (body.action === 'share' && !invitation && body.approved === true &&
        (keys === 'action,approved,report' || keys === 'action,approved,minutes,report')) {
      // Earlier phones promise five minutes and omit the field. Never extend those approvals.
      const minutes = Object.hasOwn(body,'minutes') ? body.minutes : 5;
      const result = call('create', { recipient:'sam', practice:site, membership, purpose,
        approved:true, minutes, alerts:true, report:body.report });
      invitation = {link:result.link};
    } else if (body.action === 'visit' && invitation && keys === 'action,choice,revision') {
      // A simultaneous change can invalidate the phone's view. Return the
      // current version instead of applying a stale decision to a new proposal.
      const change = practice.phone(token,'visit',{...invitation,choice:body.choice,revision:body.revision});
      if (change.status !== 200 && change.status !== 409) throw new Error('Action declined');
      if (change.status === 409) return {ended:false, conflict:true, visit:call('visit',{...invitation,choice:'status'})};
    } else if (['withdraw','cancelVisit','moveVisit'].includes(body.action) && invitation && keys === 'action') {
      call('revoke', invitation);
      return body.action === 'withdraw' ? {ended:true, withdrawn:true} : {ended:true,reason:body.action};
    } else if (body.action !== 'status' || keys !== 'action') {
      throw new Error('Invalid action');
    }
    if (!invitation) return {ended:false};
    const consent = call('consent', invitation);
    if (consent.ended) return {ended:true};
    const seconds = Math.ceil((consent.expires - Date.now()) / 1000);
    return {ended:false, seconds, opened:call('history',invitation).events.includes('opened'),
      visit:call('visit',{...invitation,choice:'status'})};
  }
  return { welcome:{name,practice:site,purpose,remaining:practice.deadline-Date.now()}, update, release };
}

function write(socket, value) {
  const bytes = Buffer.from(JSON.stringify(value));
  const length = Buffer.alloc(4);
  length.writeUInt32BE(bytes.length);
  socket.write(Buffer.concat([length, bytes]));
}

// The app sends one length-prefixed JSON object at a time. Bound the allocation
// before parsing and end the session on malformed or unexpected messages.
function listen(socket, handle) {
  let pending = Buffer.alloc(0);
  socket.on('data', chunk => {
    try {
      pending = Buffer.concat([pending, chunk]);
      if (pending.length < 4) return;
      const length = pending.readUInt32BE();
      if (length < 2 || length > 4096 || pending.length > length+4) throw new Error();
      if (pending.length === length+4) {
        const message = JSON.parse(pending.subarray(4).toString());
        pending = Buffer.alloc(0);
        handle(message);
      }
    } catch { socket.destroy(); }
  });
}

export function wirelessPractice(local = wifiAddress(), identity = computerIdentity(), account = practitionerAccount()) {
  const practice = startPractice(Date.now,account,true);
  const connected = new Map();
  const sockets = new Set();
  const denied = {status:403,body:{error:'Unavailable'}};
  let browser, pairing = false, attempts = 0, stopped = false;

  function startPhone(host, code) {
    return new Promise(resolve => {
      let session, patient, tls, done = false;
      const socket = connect({host, localAddress:local, port:49771, family:4});
      const timeout = setTimeout(stop, 6000);
      function stop() {
        if (done) return;
        done = true;
        clearTimeout(timeout);
        sockets.delete(stop);
        if (session) {
          connected.delete(patient);
          session.release();
        }
        tls?.destroy();
        socket.destroy();
        resolve(false);
      }
      sockets.add(stop);
      socket.once('error', stop);
      socket.once('close', stop);
      socket.once('connect', () => {
        socket.setNoDelay();
        // The computer is the TLS server on this already connected socket.
        // The phone validates its certificate before reading the one-use code.
        tls = new TLSSocket(socket, {isServer:true, secureContext:identity});
        tls.once('error', stop);
        tls.once('close', stop);
        tls.setTimeout(4500, stop);
        tls.once('secure', () => write(tls,{code:code.slice(3)}));
        listen(tls, message => {
          if (stopped || done || Date.now() >= practice.deadline) return stop();
          if (!session) {
            patient = message?.patient;
            if (!patient || Object.keys(message).length !== 1 || connected.has(patient)) return stop();
            session = phoneSession(practice,patient);
            connected.set(patient,session);
            clearTimeout(timeout);
            write(tls,session.welcome);
            resolve(true);
          } else {
            const response = session.update(message);
            write(tls,response);
            if (response.ended) tls.end();
          }
        });
      });
    });
  }

  async function web(action, token, body) {
    if (stopped || Date.now() >= practice.deadline) return denied;
    if (action === 'pair') {
      const host = destination(local,body?.code);
      if (!host || Object.keys(body).length !== 1 || pairing || attempts >= 5
          || connected.size >= 2 || (browser && token !== browser)) return denied;
      attempts++;
      pairing = true;
      try {
        if (!await startPhone(host,body.code) || stopped) return denied;
        if (!browser) browser = practice.web('pair', null, {code:practice.pairCode}).body.token;
        if (!browser) return denied;
        attempts = 0;
        return {status:200,body:{token:browser}};
      } finally {
        pairing = false;
      }
    }
    if (!browser || token !== browser) return denied;
    const result = practice.web(action,token,body);
    if (action === 'list' && result.status === 200) result.body.phones = connected.size;
    if (action === 'end' && result.status === 200) stopped = true;
    return result;
  }

  function close() {
    stopped = true;
    for (const stop of sockets) stop();
    practice.close();
  }
  return {wireless:true, deadline:practice.deadline, web, close};
}
