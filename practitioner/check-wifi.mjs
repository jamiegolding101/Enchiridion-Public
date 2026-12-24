// ADB controls the isolated test screens only. All pairing traffic, reports,
// status and withdrawal messages use the same Wi-Fi code as the owner app.
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { once } from 'node:events';
import { setTimeout as sleep } from 'node:timers/promises';
import { adb, findPhone, packageName } from '../backend/usb.mjs';
import { inboxServer, port, examples } from './service.mjs';
import { wirelessPractice } from './wireless.mjs';
import { practitionerAccount } from './chatgpt-account.mjs';
import { generateInsight } from '../auth/chatgpt-plan.mjs';
import { evidenceFor } from '../backend/fern-chatgpt.mjs';
import { mkdirSync, writeFileSync } from 'node:fs';

const live = process.argv[2] === '-live';
const showRiley = live && process.argv[3] === '-show-riley';
const rileyOnly = !live && process.argv[3] === '-riley';
const independent = live || rileyOnly || process.argv[3] === '-independent';
const mode = live ? '-chat' : process.argv[2] || '';
// An optional observer can drive the real browser controls from Squarespace.
// Only synthetic responses are available, even if an owner account exists.
const browserModel = !live && mode === '-chat' && process.argv[3] === '-browser' ? process.argv[4] : null;
if (browserModel) assert.ok(['A069','T450H'].includes(browserModel));
assert.ok(['','-short','-close','-goals','-chat','-pilot','-expire'].includes(mode));
const pilot = ['-pilot','-expire'].includes(mode) || process.argv[3] === '-pilot';
const cases = [['A069','maya'],['T450H',pilot || mode === '-chat' ? 'riley' : 'noah']];
if (mode === '-expire' && process.argv[3] === '-single') {
  const model = process.argv[4];
  assert.ok(['A069','T450H'].includes(model));
  cases.splice(0,2,[model,'riley']);
}
if (pilot && process.argv.includes('-swap')) {
  cases[0][1] = 'riley';
  cases[1][1] = 'maya';
}
const origin = 'http://127.0.0.1:' + port;
let simulatedCalls = 0;
// Exercise the provider request and streaming parser locally. No network fallback.
const simulated = {
  status:() => ({connected:true,simulated:true,session:'trial',label:'Local simulation',models:[{id:'fixture',name:'Simulated reply · offline'}]}),
  disconnect() {},
  send:({model,prompt,signal}) => generateInsight({accessToken:'fixture',model,prompt,signal,
    fetchImpl:async (url,request) => {
      const body = JSON.parse(request.body);
      assert.equal(body.store,false);
      assert.equal(body.stream,true);
      assert.deepEqual(body.input,[{role:'user',content:prompt}]);
      simulatedCalls++;
      const trend = prompt.includes('24/28');
      const text = trend ? [
        'Priority · Some mornings still feel tiring despite longer walks [1].',
        'Sleep rose from 6.25 to 7.25 hours and exercise from 15 to 35 minutes, each logged on 24/28 days per period [2].',
        'Mood rose from 2.5 to 3.5 out of 5 and energy from 4.5 to 6.5 out of 10, each logged on 28/28 days per period [2].',
        'These averages cannot identify which mornings felt tiring or why.',
        'Ask together · What stands out about those mornings?'
      ].join('\n')
        : 'Priority · Tired mornings [1]. Sleep averaged 7 hours over 6/7 days [2]. Ask together · What stands out about those mornings?';
      return new Response('data: ' + JSON.stringify({type:'response.output_text.delta',delta:text})
        + '\n\ndata: {"type":"response.completed","response":{"status":"completed"}}\n\n',
        {headers:{'Content-Type':'text/event-stream'}});
    }})
};
const account = live ? practitionerAccount() : simulated;
if (live) {
  console.log('Sign in on this computer within 15 minutes:',await account.connect({test:true,showRiley}));
  while (account.status().connecting) await sleep(500);
  if (!account.status().connected) {
    console.error(account.status().error || 'No sign-in');
    console.error('No examples sent. Run Test-Fern-ChatGPT.cmd to start a new sign-in.');
    process.exit(1);
  }
  console.log('Connected. Starting the two fictional trials.');
}
const trial = wirelessPractice(undefined,undefined,account);
const inbox = inboxServer(trial, () => {});
const running = new Set();
let token;

async function request(path, body = {}, status = 200) {
  const headers = {Origin:origin, 'Content-Type':'application/json'};
  if (token) headers.Authorization = 'Bearer ' + token;
  const response = await fetch(origin+'/'+path,{method:'POST',headers,body:JSON.stringify(body)});
  assert.equal(response.status,status,path);
  return response.json();
}

async function launch(model, patient) {
  const phone = findPhone(model);
  assert.equal(phone.command(['reverse','--list']).toString().trim(), '', 'Disable prior USB forwarding for this test');
  const phase = mode === '-pilot' && patient === 'maya' ? '-close' : mode;
  const args = ['-s',phone.serial,'shell','am','instrument','-w','-e','phase','wifi-'+patient+phase,
    packageName+'/au.equinoxsolstice.enchiridion.dev.LiveChecks'];
  const child = spawn(adb,args,{timeout:mode === '-expire' ? 360000 : mode === '-chat' ? 165000 : 65000,windowsHide:true});
  running.add(phone);
  let output = '';
  child.stdout.on('data',data => { output += data.toString(); });
  const complete = once(child,'close').then(() => {
    running.delete(phone);
    const pass = output.includes('checks=Passed Wi-Fi trial') && output.includes('INSTRUMENTATION_CODE: -1');
    if (!pass) console.log(model, output.match(/AssertionError: [^\r\n]{1,90}|[A-Za-z.]+Exception/)?.[0] || 'Screen check interrupted');
    return pass;
  });
  for (let attempt = 0; attempt < 160; attempt++) {
    const code = output.match(/testPair=(\d{11})/)?.[1];
    if (code) {
      if (browserModel) {
        console.log('Enter this single-use fictional QA code in the local inbox:',code);
        return {complete};
      }
      const result = await request('pair',{code});
      assert.ok(result.token);
      if (token) assert.ok(token === result.token);
      token = result.token;
      console.log(model,'paired over Wi-Fi via the Enchiridion menu');
      return {complete};
    }
    if (!running.has(phone)) break;
    await sleep(160);
  }
  throw new Error(model + ' did not display the Wi-Fi screen.');
}

async function waitCount(count) {
  for (let i=0; i<80; i++) {
    const {rows} = await request('list');
    if (rows.length === count) return rows;
    await sleep(180);
  }
  throw new Error('Unexpected inbox count');
}

async function verifyVisit(row) {
  const status = () => request('visit',{id:row.id,choice:'status'});
  const choose = (choice,revision) => request('visit',{id:row.id,choice,revision});
  const first = await status();
  assert.equal(first.ai,false);
  assert.equal(first.compare,false);
  assert.equal(first.goal,undefined);
  await choose('propose',first.revision);
  for (let attempt = 0; attempt < 95; attempt++) {
    const state = await status();
    if (state.goal.status === 'counter') {
      assert.equal(state.goal.progress,false);
      await choose('agree',state.revision);
    } else if (state.ai) {
      assert.equal(state.goal.status,'agreed');
      assert.equal(state.goal.version,row.name === 'Maya Chen' ? 2 : 1);
      assert.ok(state.goal.progress && state.comparison);
      const priorities = row.name === 'Maya Chen';
      const prepared = await choose(priorities ? 'priorities' : 'coverage',state.revision);
      assert.equal(prepared.uses,1);
      assert.match(prepared.brief.text,priorities ? /Which mornings felt different/ : /Seven-day summary/);
      console.log(row.name,'goal, progress, comparison and preparation matched');
      return;
    }
    await sleep(140);
  }
  throw new Error('No approval received for ' + row.name);
}

let lastSend = Promise.resolve();
// This opt-in export exists only for the fixed fictional QA case. Never write
// the practitioner's credentials, other replies, or anything from a journal.
function saveRileyExample(brief) {
  const expected = evidenceFor(examples.get('riley').copies[1]);
  assert.deepEqual(brief.sources,expected);
  const folder = new URL('../build/practitioner/',import.meta.url);
  mkdirSync(folder,{recursive:true});
  const date = new Date(brief.at).toISOString();
  const file = 'riley-live-' + date.replace(/[:.]/g,'-') + '.txt';
  const text = ['Riley Hart · Fictional appointment preparation','ChatGPT · ' + brief.model + ' · ' + date,
    'Draft for practitioner review', '', brief.text, '', 'Approved fictional sources', ...expected].join('\n');
  writeFileSync(new URL(file,folder),text+'\n',{encoding:'utf8',flag:'wx'});
  console.log('Fictional report saved in build/practitioner/',file);
}

async function verifyChat(row) {
  const id = row.id;
  const state = () => request('visit',{id,choice:'status'});
  const model = (await request('chat',{choice:'account'})).models[0].id;
  const preview = revision => ({choice:'preview',id,revision,model});
  for (let i=0; i<120; i++) {
    const current = await state();
    if (current.chatAllowed) {
      assert.equal(current.ai,false);
      assert.equal(current.uses,0);
      lastSend = lastSend.then(async () => {
        const {prompt,ticket} = await request('chat',preview(current.revision));
        assert.doesNotMatch(prompt,/Maya|Riley|Fern Practice|veranda|garden/);
        if (row.name === 'Riley Hart') {
          for (const phrase of ['24/28','28/28','15 min','35 min','+20 min','7.25 hours','6.25 hours',
            '2.5 / 5','3.5 / 5','4.5 / 10','6.5 / 10'])
            assert.ok(prompt.includes(phrase));
        } else assert.match(prompt,/7 h · 6\/7/);
        await request('chat',{choice:'send',id,ticket});
        await request('chat',{choice:'send',id,ticket},409);
      });
      await lastSend;
      break;
    }
    await sleep(120);
  }
  for (let i=0; i<520; i++) {
    const current = await state();
    if (current.chatError) throw new Error(current.chatError);
    if (current.chatBrief) {
      assert.equal(current.uses,1);
      assert.equal(current.chatBrief.reviewed,false);
      assert.equal(current.chatBrief.sources.length,2);
      assert.ok(current.chatBrief.text.includes('[1]') && current.chatBrief.text.includes('[2]'));
      if (!live && row.name === examples.get('riley').name) {
        for (const phrase of ['24/28','28/28','2.5 to 3.5','4.5 to 6.5','cannot identify'])
          assert.ok(current.chatBrief.text.includes(phrase));
      }
      if (showRiley && row.name === examples.get('riley').name) saveRileyExample(current.chatBrief);
      await request('visit',{choice:'reviewChat',revision:current.revision,id});
      for (let j=0; j<50; j++) {
        const stopped = await state();
        if (!stopped.chatAllowed) {
          assert.equal(stopped.chatBrief,undefined);
          await request('chat',preview(stopped.revision),409);
          console.log(row.name,live ? 'live ChatGPT' : 'simulated ChatGPT','cited reply, review and withdrawal passed');
          return;
        }
        await sleep(100);
      }
      throw new Error('Missing withdrawal');
    }
    await sleep(180);
  }
  throw new Error('No ChatGPT brief received');
}

// A USB disconnect on one handset must not discard the other handset's test.
// Wait for the missing QA app using the current short-lived login. Only retry
// the connection stage. Once a report is opened, never retry a send.
async function checkOnePhone(model, patient) {
  const stopWaiting = trial.deadline - 140000;
  let warned = false;
  while (Date.now() < stopWaiting) {
    try {
      const phone = findPhone(model);
      const info = phone.command(['shell','dumpsys','window','policy']).toString();
      if (!/\binputRestricted=true\b/.test(info)) break;
    } catch { /* Leave other devices alone while this one is disconnected. */ }
    if (!warned) console.log('Waiting for',model,'to be connected and unlocked.');
    warned = true;
    await sleep(2500);
  }
  if (Date.now() >= stopWaiting) throw new Error(model + ' was not ready before the trial deadline.');
  let result;
  for (let attempt=0; attempt<3; attempt++) {
    try {
      result = await launch(model,patient);
      break;
    } catch (problem) {
      if (attempt === 2 || running.size) throw problem;
      await sleep(3000);
    }
  }
  const [row] = await waitCount(1);
  const example = examples.get(patient);
  assert.ok(row.name === example.name && !row.link && !row.report);
  const copy = await request('open',{id:row.id});
  assert.ok(copy.report === example.copies[1]);
  console.log(model,example.name,'approved report matched');
  await verifyChat(row);
  assert.ok(await result.complete);
  await waitCount(0);
  await request('open',{id:row.id},404);
  console.log(model,'opening receipt passed and old copy refused');
}

async function verifyRiley(rows) {
  const {id} = rows.find(row => row.name === examples.get('riley').name);
  const other = rows.find(row => row.id !== id);
  const status = () => request('visit',{id,choice:'status'});
  const change = (choice,revision,expected=200) => request('visit',{id,choice,revision},expected);
  async function until(test) {
    for (let i=0;i<110;i++) {
      const state = await status();
      if (test(state)) return state;
      await sleep(140);
    }
    throw new Error('Riley did not reach the expected visit state');
  }
  const first = await status();
  assert.ok(first.includesComparison && !first.dashboard && !first.ai && !first.chatAllowed);
  await change('priorities',first.revision,409);
  const plan = await request('plan',{choice:'subscribe',version:0});
  assert.ok(plan.dashboard && plan.currency === 'aud' && plan.amount === 1500);
  const paid = await status();
  assert.ok(!paid.ai && !paid.chatAllowed && !paid.goal);
  await change('propose',paid.revision);
  const counter = await until(s=>s.goal?.status === 'counter');
  assert.ok(counter.goal.version === 2 && !counter.goal.progress && counter.goal.text.includes('twice'));
  const agreement = await change('agree',counter.revision);
  assert.equal(agreement.goal.review,counter.goal.review);
  assert.ok(!agreement.goal.progress);
  const allowed = await until(s=>s.ai && s.goal.progress);
  assert.ok(!allowed.chatAllowed);
  await request('open',{id:other.id},404);
  assert.equal((await request('list')).rows[0].id,id);
  const question = await change('priorities',allowed.revision);
  assert.ok(question.brief.text.includes('My walks are getting longer'));
  const checked = await change('review',question.revision);
  assert.ok(checked.brief.reviewed);
  const coverage = await change('coverage',checked.revision);
  assert.ok(!coverage.brief.reviewed && coverage.uses === 2);
  for (const figure of ['7.25 hours','6.25 hours','35 min','15 min','3.5 / 5','6.5 / 10','24/28','28/28'])
    assert.ok(coverage.brief.text.includes(figure));
  assert.ok((await change('review',coverage.revision)).brief.reviewed);
  const stopped = await until(s=>!s.ai && !s.goal.progress);
  assert.equal(stopped.brief,undefined);
  await change('coverage',stopped.revision,409);
  assert.equal((await request('plan',{choice:'refund',version:plan.version})).dashboard,false);
  assert.ok((await request('open',{id})).report === examples.get('riley').copies[1]);
  console.log('Riley passed isolation, counterproposal, private progress, two reviewed briefs, withdrawal and local refund.');
}

async function checkTogether() {
  const started = Date.now();
  const results = [];
  for (const [model,id] of cases) results.push(await launch(model,id));
  const rows = await waitCount(cases.length);
  if (pilot) assert.equal((await request('plan')).dashboard,false);
  if (mode === '-goals') {
    assert.equal((await request('plan')).dashboard,false);
    const plan = await request('plan',{choice:'subscribe',version:0});
    assert.ok(plan.dashboard && plan.currency === 'aud' && plan.amount === 1500);
  }
  for (const [,id] of cases) {
    const example = examples.get(id);
    const row = rows.find(item => item.name === example.name);
    assert.ok(row && !row.link && !row.report);
    const copy = await request('open',{id:row.id});
    assert.ok(copy.report === example.copies[mode === '-short' ? 0 : 1]);
    console.log(example.name, mode === '-short' ? 'short copy matched' :
      id === 'riley' ? 'eight-week report matched' : 'seven-day report matched');
  }
  if (mode === '-expire') {
    for (const row of rows) assert.ok(row.expires >= started+300000 && row.expires <= Date.now()+300000);
    console.log('Waiting for five-minute expiry on',cases.map(([model])=>model));
    // Each clock starts on approval. Pairing two phones takes several seconds.
    const [early,late] = [...rows].sort((a,b)=>a.expires-b.expires);
    if (late) console.log('Approval times differ by',late.expires-early.expires,'ms');
    // Distinguish a lost device or Wi-Fi session from scheduled expiry.
    while (early.expires - Date.now() > 27000) {
      await sleep(20000);
      for (const phone of running) assert.equal(phone.command(['get-state']).toString().trim(),'device');
      assert.equal(running.size,cases.length,'Android screen check stopped before expiry');
      const active = (await request('list')).rows;
      console.log(Math.round((Date.now()-started)/1000),'seconds elapsed. Active reports:',active.map(row=>row.name));
      assert.equal(active.length,cases.length,'Report disappeared before expiry');
    }
    await sleep(early.expires - Date.now() - 7000);
    assert.equal((await request('list')).rows.length,cases.length);
    await sleep(early.expires - Date.now() + 150);
    await request('open',{id:early.id},404);
    if (late && late.expires-Date.now() > 500) {
      const remaining = (await request('list')).rows;
      assert.deepEqual(remaining.map(r=>r.id),[late.id]);
      console.log('First report expired independently. The second was still available.');
    }
    if (late) {
      await sleep(late.expires - Date.now() + 150);
      await request('open',{id:late.id},404);
    }
  }
  if (mode === '-pilot') await verifyRiley(rows);
  if (mode === '-goals') await Promise.all(rows.map(verifyVisit));
  if (mode === '-chat') {
    // The paired browser has a single outstanding preview at any one time.
    await Promise.all(rows.map(verifyChat));
    if (!live) assert.equal(simulatedCalls,2);
  }
  for (const result of results) assert.ok(await result.complete);
  await waitCount(0);
  for (const {id} of rows) await request('open',{id},404);
  if (mode === '-expire') {
    assert.ok(Date.now() >= Math.max(...rows.map(row=>row.expires)));
    console.log('Five-minute expiry confirmed on screen and in the inbox for',cases.map(([model])=>model));
    return;
  }
  if (mode === '-goals') {
    for (const row of rows) await request('visit',{id:row.id,choice:'status'},404);
    console.log('Both phones saw preparation use. Access refused after cancellation and rescheduling.');
  } else if (mode === '-pilot') {
    for (const row of rows) await request('visit',{id:row.id,choice:'status'},404);
    console.log('Both receipts passed. Access refused after screen exit and visit change.');
  } else console.log('Both opening receipts passed. Old copies refused after',mode==='-close'?'leaving the screen':'withdrawal');
}

try {
  inbox.listen(port,'127.0.0.1');
  await once(inbox,'listening');
  if (browserModel) {
    const {complete} = await launch(browserModel,'riley');
    assert.ok(await complete);
    assert.equal(simulatedCalls,1);
    console.log(browserModel,'confirmed review and withdrawal through the browser.');
  } else if (independent && mode === '-chat') {
    await checkOnePhone('T450H','riley');
    if (!rileyOnly) await checkOnePhone('A069','maya');
    if (!live) assert.equal(simulatedCalls,rileyOnly ? 1 : 2);
  } else await checkTogether();
  if (!browserModel) await request('end');
} finally {
  for (const phone of running) phone.command(['shell','am','force-stop',packageName]);
  inbox.close();
  inbox.closeAllConnections();
  trial.close();
}
