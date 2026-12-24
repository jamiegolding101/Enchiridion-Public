import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { runInNewContext } from 'node:vm';
import { connectedPage } from './build.mjs';
import { examples, startPractice } from './service.mjs';

// Run the actual inbox event handlers with a small in-memory page. These tests
// control when a response arrives so a slow read can cross a hide or close event.
function page(t, wireless = false, account = null, patient = 'maya') {
  const practice = startPractice(Date.now,account);
  t.after(practice.close);
  const token = practice.phone(null, 'login', practice.owners.get(patient)).body.token;
  const phone = (action, body) => practice.phone(token, action, body).body;
  const {practice: recipientPractice, membership, purpose} = phone('review', {recipient:'sam'});
  let invitation;
  function share(full = true) {
    const {link} = phone('create', {practice:recipientPractice, membership, purpose,
      recipient:'sam', approved:true, minutes:5, alerts:true, report:examples.get(patient).copies[Number(full)]});
    invitation = {link};
  }
  function element() {
    return {
      children: [], dataset: {},
      append(...nodes) { this.children.push(...nodes); },
      setAttribute(key, value) { this[key] = value; },
      removeAttribute(key) { delete this[key]; },
      replaceChildren() { this.children = []; }
    };
  }
  const parts = {};
  for (const [,id] of connectedPage(wireless).matchAll(/\bid="([^"]+)"/g)) parts[id] = element();
  if (wireless) parts.pairCode.dataset.wireless = 'true';
  let poll, onVisibility, timer;
  const document = {
    getElementById: id => parts[id], createElement: element,
    addEventListener(event, handler) { if (event === 'visibilitychange') onVisibility = handler; }
  };
  const controls = {
    document, window: {addEventListener() {}}, AbortSignal, confirm: () => true,
    setInterval(handler) { poll = handler; }, clearInterval() { poll = undefined; },
    setTimeout(handler) { timer = handler; }, clearTimeout() { timer = undefined; },
    async fetch(path, options) {
      const auth = options.headers.Authorization?.slice('Bearer '.length);
      const body = JSON.parse(options.body);
      // Skip the physical Wi-Fi handshake only. The trial still issues a browser token.
      if (wireless && path === '/pair') {
        assert.equal(body.code, '001' + practice.pairCode);
        body.code = practice.pairCode;
      }
      const result = await practice.web(path.slice(1), auth, body);
      return {ok:result.status === 200, json:async () => result.body};
    }
  };
  runInNewContext(readFileSync(new URL('inbox.js', import.meta.url), 'utf8'), controls);
  parts.pairCode.value = (wireless ? '001' : '') + practice.pairCode;
  return {parts, share, poll:() => poll(), expire:() => timer(),
    hide() { document.hidden = true; onVisibility(); },
    history: () => phone('history', invitation).events,
    choose(choice) {
      const {revision} = phone('visit',{...invitation,choice:'status'});
      const state = phone('visit',{...invitation,choice,revision});
      assert.equal(state.revision,revision+1);
    },
    revoke: () => phone('revoke', invitation)};
}

test('Riley keeps a statement-only copy through a plan change and a new two-period copy needs fresh consent', async t => {
  let sends = 0;
  const session = page(t,true,{
    status:() => ({connected:true,simulated:true,session:'fixture',models:[{name:'Test model',id:'local'}]}),
    send:async () => {sends++; return 'Priority [1]. Four measures [2].';},
    disconnect() {}
  },'riley');
  const ui = session.parts;
  await ui.join.onclick();
  assert.equal(ui.count.textContent,'0');
  session.share(false);
  await session.poll();
  await ui.rows.children[0].onclick();
  await ui.subscribe.onclick();
  assert.equal(ui.report.textContent,examples.get('riley').copies[0]);
  assert.equal(ui.modelBox.hidden,true);
  session.choose('allowAI');
  await session.poll();
  await ui.coverage.onclick();
  assert.match(ui.brief.textContent,/No measurements/);
  session.revoke();
  await session.poll();
  assert.equal(ui.brief.textContent,'');
  session.share();
  await session.poll();
  await ui.rows.children[0].onclick();
  assert.equal(ui.coverage.hidden,true);
  assert.match(ui.comparison.textContent,/Both four-week periods/);
  await ui.propose.onclick();
  session.choose('counter');
  await session.poll();
  await ui.agree.onclick();
  assert.equal(ui.progress.textContent,'Progress private');
  session.choose('progress');
  session.choose('allowAI');
  await session.poll();
  await ui.coverage.onclick();
  assert.match(ui.brief.textContent,/7\.25 hours/);
  assert.equal(ui.modelBox.hidden,true);
  session.choose('allowChat');
  await session.poll();
  await ui.previewChat.onclick();
  assert.match(ui.chatPrompt.textContent,/6\.5 \/ 10/);
  assert.equal(ui.sendChat.textContent,'Simulate reply locally');
  assert.doesNotMatch(ui.sendNotice.textContent,/Uses your plan/);
  assert.doesNotMatch(ui.chatPrompt.textContent,/Riley|twice this week|veranda|garden/);
  assert.equal(sends,0);
  await ui.sendChat.onclick();
  await session.poll();
  await ui.reviewChat.onclick();
  assert.equal(sends,1);
  session.choose('stopChat');
  await session.poll();
  assert.equal(ui.chatReply.textContent,'');
  assert.match(ui.brief.textContent,/7\.25 hours/);
  await ui.refund.onclick();
  assert.equal(ui.progress.textContent,'Progress private');
  assert.equal(ui.report.textContent,examples.get('riley').copies[1]);
  session.choose('stopAI');
  await session.poll();
  assert.equal(ui.brief.textContent,'');
  session.revoke();
  await session.poll();
  assert.equal(ui.count.textContent,'0');
  assert.equal(ui.report.textContent,'');
});

test('the paired inbox previews, sends, shows citations and clears a reviewed brief', async t => {
  let sent;
  const trial = page(t,true,{
    status:() => ({connected:true,session:'fake',label:'Test',models:[{id:'example',name:'Example model'}]}),
    send:async request => {sent = request.prompt; return 'Question [1]. Coverage [2].';},
    disconnect() {}
  });
  const ui = trial.parts;
  trial.share();
  await ui.join.onclick();
  await ui.rows.children[0].onclick();
  assert.equal(ui.modelBox.hidden,true);
  trial.choose('allowChat');
  await trial.poll();
  assert.equal(ui.modelBox.hidden,false);
  await ui.previewChat.onclick();
  assert.match(ui.chatPrompt.textContent,/6\/7 days/);
  assert.equal(ui.sendChat.textContent,'Send to ChatGPT');
  assert.match(ui.sendNotice.textContent,/Uses your plan/);
  assert.equal(sent,undefined);
  ui.model.onchange();
  assert.equal(ui.chatPrompt.textContent,'');
  await ui.previewChat.onclick();
  const expected = ui.chatPrompt.textContent;
  await ui.sendChat.onclick();
  await trial.poll();
  assert.equal(sent,expected);
  assert.match(ui.chatReply.textContent,/Question/);
  assert.match(ui.chatSources.textContent,/\[2\] Selected/);
  await ui.reviewChat.onclick();
  assert.match(ui.chatStatus.textContent,/Reviewed/);
  trial.choose('stopChat');
  await trial.poll();
  for (const id of ['chatPrompt','chatSources','chatReply','chatStatus']) assert.equal(ui[id].textContent,'');
  assert.equal(ui.replyBox.hidden,true);
});

test('the inbox shows an approved copy, then removes its text and button on withdrawal', async t => {
  const trial = page(t);
  const ui = trial.parts;
  await ui.join.onclick();
  assert.equal(ui.pair.hidden, true);
  assert.equal(ui.pairCode.value, '');
  assert.equal(ui.count.textContent, '0');
  trial.share();
  await trial.poll();
  assert.deepEqual(trial.history(), ['approved']);
  await ui.rows.children[0].onclick();
  assert.equal(ui.report.textContent, examples.get('maya').copies[1]);
  assert.deepEqual(trial.history(), ['approved','opened']);
  trial.revoke();
  await trial.poll();
  assert.equal(ui.rows.children.length, 0);
  assert.equal(ui.contents.hidden, true);
  assert.equal(ui.report.textContent, '');
  await ui.end.onclick();
  assert.equal(ui.end.hidden, true);
});

test('expiry clears the visible text and hiding the tab cancels a late response', async t => {
  const trial = page(t);
  const ui = trial.parts;
  trial.share();
  await ui.join.onclick();
  const button = ui.rows.children[0];
  await button.onclick();
  assert.equal(ui.contents.hidden, false);
  trial.expire();
  assert.equal(ui.report.textContent, '');
  const pending = button.onclick();
  trial.hide();
  await pending;
  assert.equal(ui.report.textContent, '');
  assert.equal(ui.contents.hidden, true);
});

test('the actual Wi-Fi inbox controls follow phone consent, refund and withdrawal', async t => {
  const trial = page(t,true);
  const ui = trial.parts;
  trial.share();
  await ui.join.onclick();
  assert.equal(ui.subscribe.hidden,false);
  await ui.rows.children[0].onclick();
  assert.equal(ui.propose.hidden,true);
  await ui.subscribe.onclick();
  assert.match(ui.planStatus.textContent,/AUD \$15\/month/);
  assert.equal(ui.propose.hidden,false);
  await ui.propose.onclick();
  trial.choose('counter');
  await trial.poll();
  assert.equal(ui.agree.hidden,false);
  await ui.agree.onclick();
  assert.match(ui.goal.textContent,/Agreed · Version 2/);
  assert.equal(ui.progress.textContent,'Progress private');
  assert.equal(ui.priorities.hidden,true);
  for (const choice of ['progress','compare','allowAI']) trial.choose(choice);
  await trial.poll();
  assert.match(ui.progress.textContent,/One completion/);
  assert.match(ui.comparison.textContent,/6 h 30 min/);
  await ui.priorities.onclick();
  assert.match(ui.brief.textContent,/Which mornings/);
  await ui.review.onclick();
  assert.equal(ui.review.hidden,true);
  await ui.refund.onclick();
  assert.equal(ui.propose.hidden,true);
  assert.doesNotMatch(ui.comparison.textContent,/6 h 30 min/);
  assert.equal(ui.contents.hidden,false);
  trial.choose('stopAI');
  await trial.poll();
  assert.equal(ui.brief.textContent,'');
  assert.equal(ui.priorities.hidden,true);
  trial.revoke();
  await trial.poll();
  assert.equal(ui.visit.hidden,true);
  for (const id of ['report','goal','progress','comparison','brief']) assert.equal(ui[id].textContent,'');
});
