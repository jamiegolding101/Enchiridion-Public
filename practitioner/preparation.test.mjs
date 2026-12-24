import test from 'node:test';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { setImmediate as settle } from 'node:timers/promises';
import { examples, startPractice } from './service.mjs';
import { practitionerAccount } from './chatgpt-account.mjs';
import { validateCallback } from '../auth/chatgpt-plan.mjs';

function fixture(t, full = true) {
  let clock = Date.now(), connected = true;
  const calls = [];
  const account = {
    status:() => ({connected,models:[{id:'fixture',name:'Fixture'}],session:connected ? 'local-only' : undefined}),
    send(request) {return new Promise((resolve,reject) => calls.push({...request,resolve,reject}));},
    disconnect() {connected = false;}
  };
  const trial = startPractice(() => clock,account);
  t.after(trial.close);
  const token = trial.phone(null,'login',trial.owners.get('riley')).body.token;
  const phone = (action,body) => trial.phone(token,action,body);
  const {purpose,practice,membership} = phone('review',{recipient:'sam'}).body;
  const {link} = phone('create',{recipient:'sam',purpose,practice,membership,
    report:examples.get('riley').copies[Number(full)],minutes:5,alerts:true,approved:true}).body;
  const browser = trial.web('pair',null,{code:trial.pairCode}).body.token;
  const web = (action,body) => trial.web(action,browser,body);
  const {id} = web('list',{}).body.rows[0];
  const state = () => web('visit',{id,choice:'status'}).body;
  const owner = (choice,revision = state().revision) => phone('visit',{link,choice,revision}).body;
  const chat = (choice,fields = {}) => web('chat',{choice,id,...fields});
  const preview = () => chat('preview',{revision:state().revision,model:'fixture'});
  const send = ticket => chat('send',{ticket});
  async function start() {
    const {ticket} = (await preview()).body;
    assert.equal((await send(ticket)).status,200);
    return ticket;
  }
  assert.equal(trial.web('chat',null,{choice:'account'}).status,403);
  assert.equal(web('open',{id}).status,200);
  return {web,owner,id,chat,preview,send,start,state,calls,advance:ms => clock+=ms,
    withdraw:() => phone('revoke',{link})};
}

test('a statement-only report cannot supply measurements or use offline permission for ChatGPT',async t => {
  const f = fixture(t,false);
  f.owner('allowAI');
  assert.equal((await f.preview()).status,409);
  f.owner('allowChat');
  const {prompt,ticket} = (await f.preview()).body;
  assert.doesNotMatch(prompt,/Riley|Hart|24\/28|Earlier|\[2\]|veranda|garden/);
  assert.equal(f.calls.length,0);
  assert.equal((await f.chat('send',{ticket,prompt:'invented'})).status,409);
  assert.equal((await f.chat('preview',{model:'other',revision:f.state().revision})).status,409);
  f.owner('stopAI');
  assert.equal((await f.send(ticket)).status,409);
  const second = (await f.preview()).body;
  f.advance(60000);
  assert.equal((await f.send(second.ticket)).status,409);
  const used = await f.start();
  assert.equal((await f.send(used)).status,409);
  assert.equal(f.calls.length,1);
  assert.equal(f.calls[0].prompt,prompt);
  f.calls[0].resolve('One question [1]');
  await settle();
  assert.equal(f.state().chatBrief.sources.length,1);
  assert.equal(f.owner('stopChat').recent[0].choice,'chatgpt');
  assert.equal(f.state().chatBrief,undefined);
});

test('a withdrawn or replaced permission never accepts an old request or late answer',async t => {
  const f = fixture(t);
  f.owner('allowChat');
  const {ticket} = (await f.preview()).body;
  f.owner('stopChat');
  f.owner('allowChat');
  assert.equal((await f.send(ticket)).status,409);
  const before = f.state().revision;
  await f.start();
  f.owner('stopChat',before);
  f.owner('allowChat');
  f.calls[0].resolve('Late reply [1] [2]');
  await settle();
  assert.equal(f.calls[0].signal.aborted,true);
  assert.equal(f.state().chatBrief,undefined);
  await f.start();
  f.withdraw();
  f.calls[1].resolve('Another late reply [1] [2]');
  await settle();
  assert.equal(f.calls[1].signal.aborted,true);
  assert.equal(f.web('open',{id:f.id}).status,404);
});

test('cancellation, missing citations and provider errors keep a previous checked draft intact', async t => {
  const f = fixture(t);
  f.owner('allowChat');
  await f.start();
  assert.match(f.calls[0].prompt,/Observed difference: \+2 \/ 10/);
  f.calls[0].resolve('Fictional [1] and [2]');
  await settle();
  const reviewed = f.web('visit',{choice:'reviewChat',id:f.id,revision:f.state().revision}).body.chatBrief;
  assert.ok(reviewed.reviewed);
  await f.start();
  assert.equal((await f.chat('cancel')).status,200);
  assert.ok(f.calls[1].signal.aborted);
  f.calls[1].resolve('Discard [1] [2]');
  await f.start();
  f.calls[2].resolve('Only [1] and an invented [3]');
  await settle();
  assert.match(f.state().chatError,/cited/);
  await f.start();
  f.calls[3].reject(new Error('Sensitive provider error'));
  await settle();
  assert.doesNotMatch(f.state().chatError,/Sensitive/);
  assert.deepEqual(f.state().chatBrief,reviewed);
  const phone = f.owner('allowAI');
  assert.equal(phone.chatBrief,undefined);
  assert.equal(phone.uses,4);
  assert.equal(phone.chatReviewed,true);
  await f.start();
  f.advance(300000);
  f.calls[4].resolve('Expired [1] [2]');
  await settle();
  assert.ok(f.calls[4].signal.aborted);
});

test('the separate loopback sign-in validates origin, state and issued model without exposing tokens',async t => {
  let remembered = false;
  const account = practitionerAccount({
    register:() => ({hostId:'urn:uuid:'+randomUUID(),remember() {remembered = true;}}),
    exchange:async (attempt,uri) => {
      const {clientId} = validateCallback(attempt,uri);
      return {clientId,identity:{subject:'demo'},accessToken:'synthetic-token',expiresAt:Date.now()+50000};
    },
    catalogue:async () => [{id:'demo',name:'Trial model'},{id:'bad name',name:'Not valid'}],
    generate:async ({accessToken}) => accessToken === 'synthetic-token' ? 'OK' : 'Failed'
  });
  t.after(account.disconnect);
  const link = new URL(await account.connect());
  const landing = await fetch(link);
  assert.equal(landing.headers.get('referrer-policy'),'same-origin');
  assert.equal(landing.headers.get('cache-control'),'no-store');
  const post = origin => fetch(link,{redirect:'manual',method:'POST',headers:{origin}});
  assert.equal((await post('https://unrelated.invalid')).status,404);
  const auth = new URL((await post(link.origin)).headers.get('location'));
  assert.equal(auth.origin,'https://auth.openai.com');
  const callback = new URL(auth.searchParams.get('redirect_uri'));
  callback.search = new URLSearchParams({state:'wrong',code:'synthetic',client_id:'client'});
  assert.equal((await fetch(callback)).status,400);
  assert.equal(remembered,false);
  callback.searchParams.set('state',auth.searchParams.get('state'));
  const done = await fetch(callback);
  assert.equal(done.status,200);
  assert.equal(remembered,true);
  const state = account.status();
  assert.doesNotMatch(JSON.stringify(state) + await done.text(),/synthetic-token/);
  assert.equal(state.models.length,1);
  const request = {session:state.session,model:'demo',prompt:'Fictional'};
  assert.equal(await account.send(request),'OK');
  assert.throws(() => account.send({...request,model:'wrong'}));
  account.disconnect();
  assert.throws(() => account.send(request));
});
