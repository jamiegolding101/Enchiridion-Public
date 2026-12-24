// Physical phones, no ADB. The operator approves both copies on the phones.
// Use the regular Fern inbox service without enabling ChatGPT or a payment plan.
import assert from 'node:assert/strict';
import { setTimeout as sleep } from 'node:timers/promises';
import { examples } from './service.mjs';
import { wirelessPractice } from './wireless.mjs';
// Run once per model. Each process owns one isolated inbox and one Riley approval.
const model = process.argv[2];
assert.ok(['A069','T450H'].includes(model),'Choose A069 or T450H');
const minutes = Number(process.argv[3] ?? 60);
assert.ok([5,15,60].includes(minutes),'Choose 5, 15 or 60 minutes');
const duration = minutes * 60000;

async function readCode() {
  const input = process.stdin;
  assert.ok(input.isTTY,'Run in an interactive terminal');
  input.setRawMode(true);
  const timeout = setTimeout(() => input.destroy(),600000);
  try {
    console.log(model,'enter one Fern trial code. Input is hidden.');
    let digits = '';
    for await (const chunk of input.iterator({destroyOnReturn:false})) {
      for (const key of chunk.toString()) {
        if (key === '\u0003') throw Error('Cancelled');
        if (/\d/.test(key)) digits += key;
        if (key === '\b' || key === '\u007f') digits = digits.slice(0,-1);
        if (key === '\r' || key === '\n') {
          if (digits.length === 11) return digits;
          digits = '';
          console.log('Expected 11 digits.');
        }
      }
    }
    throw Error('Timed out waiting for pairing');
  } finally {
    clearTimeout(timeout);
    if (!input.destroyed) input.setRawMode(false);
    input.pause();
  }
}

async function checkExpiry(trial,token) {
  async function request(action, body = {}, expected = 200) {
    const result = await trial.web(action,token,body);
    assert.equal(result.status,expected,action + ' returned ' + result.status);
    return result.body;
  }
  let report, lastSeen, nextLog = 0;
  while (true) {
    const before = Date.now();
    const {rows,phones} = await request('list');
    if (!report && rows.length) {
      report = rows[0];
      assert.equal(report.name,examples.get('riley').name);
      assert.ok(report.expires > before+duration-2000 && report.expires <= Date.now()+duration,'Unexpected duration');
      const copy = await request('open',{id:report.id});
      const scope = examples.get('riley').copies.indexOf(copy.report);
      assert.ok(scope >= 0,'Expected a recognised Riley copy');
      console.log(model,scope===0?'Riley statement only':'Riley both periods','deadline',new Date(report.expires).toLocaleTimeString('en-AU'));
    }
    if (report && !rows.length) {
      assert.ok(Date.now() >= report.expires,'Access ended early');
      assert.ok(report.expires-lastSeen < 2000,'Missing observation near deadline');
      await request('open',{id:report.id},404);
      console.log(model,'expired. Last seen',report.expires-lastSeen,'ms before expiry.');
      break;
    }
    assert.equal(phones,1,'Phone disconnected early');
    if (report) {
      assert.equal(rows.length,1);
      assert.equal(rows[0].id,report.id);
      assert.equal(rows[0].expires,report.expires);
      assert.ok(before < report.expires,'Listed past expiry');
      lastSeen = before;
    } else assert.ok(before < trial.deadline-duration-1000,'Insufficient trial time');
    if (before >= nextLog) {
      console.log(model,report ? Math.ceil((report.expires-before)/1000)+' seconds remaining' : 'Waiting for approval');
      nextLog = before+30000;
    }
    await sleep(250);
  }
  // Let the phone receive its own expiry message before closing the trial.
  await sleep(3000);
  const final = await request('list');
  assert.equal(final.rows.length,0);
  assert.equal(final.phones,0);
  await request('open',{id:report.id},404);
  console.log(model,'PASS. Empty inbox, phone disconnected and both reopen attempts refused.');
}

for (let attempt=0; attempt<3; attempt++) {
  const code = await readCode();
  const trial = wirelessPractice(undefined,undefined,null);
  try {
    const pairing = await trial.web('pair',null,{code});
    if (pairing.status!==200 && attempt<2) {
      console.log(model,'not paired. Choose Riley again.');
      continue;
    }
    assert.equal(pairing.status,200);
    console.log(model,'paired. Approve either fictional Riley copy for',minutes,'minutes.');
    await checkExpiry(trial,pairing.body.token);
    break;
  } finally {
    trial.close();
  }
}
