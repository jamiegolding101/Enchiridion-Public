// The paired session and displayed text live in this tab only.
const byId = id => document.getElementById(id);
const wireless = byId('pairCode').dataset.wireless === 'true';
let session;
let selected;
let polling;
let busy = false;
let generation = 0;
let expiryTimer;
let plan;
let visit;
let account;
let preview;

function discardPreview() {
  preview = null;
  byId('previewBox').hidden = true;
  byId('chatPrompt').textContent = byId('sendNotice').textContent = '';
}

function showChat() {
  discardPreview();
  const brief = visit?.chatBrief;
  byId('chatPanel').hidden = !account || !visit;
  byId('replyBox').hidden = !brief;
  byId('sourceBox').open = false;
  byId('chatReply').textContent = brief?.text ?? '';
  byId('chatSources').textContent = brief?.sources.join('\n\n') ?? '';
  byId('chatError').textContent = visit?.chatError ?? '';
  byId('chatStatus').textContent = brief
    ? (brief.reviewed ? 'Reviewed' : 'Draft · Check against report') + ' · ' + brief.model + ' · ' + time(brief.at) : '';
  byId('reviewChat').hidden = !brief || brief.reviewed || visit.chatPending;
  byId('modelBox').hidden = !visit?.chatAllowed || !account?.connected || visit.chatPending;
  byId('cancelChat').hidden = !visit?.chatPending;
  byId('chatPermission').textContent = !visit ? '' : !visit.chatAllowed
    ? 'Waiting for separate ChatGPT permission on the phone. Opening a report or allowing offline preparation cannot grant this.'
    : visit.chatPending ? 'Waiting for ChatGPT. Cancelling discards this reply. A sent request cannot be recalled.'
    : !account?.connected ? 'Permission granted. Connect your practitioner ChatGPT account to preview the request.'
    : 'Approved until ' + time(visit.until) + '. Only the fictional statement and any approved figures are included. Each request appears on the phone.';
}

function showAccount(next) {
  if (preview && Date.now() >= preview.expires) discardPreview();
  if (JSON.stringify(account) === JSON.stringify(next)) return;
  account = next;
  // Only the isolated QA runner can set this flag. A real account always
  // displays the provider and usage warning, regardless of its model name.
  const simulated = next.simulated === true;
  byId('accountHelp').textContent = simulated
    ? 'Offline test. No sign-in, external request or ChatGPT credits are used.'
    : 'Use your own ChatGPT plan. Sign-in lasts for this trial. Check your plan or credit balance before sending.';
  byId('requestHeading').textContent = simulated ? 'Local simulation · Preview' : 'Exact request to OpenAI';
  byId('sendChat').textContent = simulated ? 'Simulate reply locally' : 'Send to ChatGPT';
  byId('accountBox').hidden = false;
  byId('accountState').textContent = next.error || (next.connected ? 'Connected · ' + next.label
    : next.connecting ? 'Use the link below to sign in, then return here.' : 'No account connected.');
  byId('connectChat').hidden = next.connected || next.connecting;
  byId('disconnectChat').hidden = simulated || (!next.connected && !next.connecting);
  byId('disconnectChat').textContent = next.connecting ? 'Cancel sign-in' : 'Disconnect';
  byId('loginLink').hidden = !next.connecting || !byId('loginLink').href;
  if (!next.connecting) byId('loginLink').removeAttribute('href');
  const menu = byId('model');
  menu.replaceChildren();
  for (const {id,name} of next.models) {
    const option = document.createElement('option');
    option.value = id;
    option.textContent = name;
    menu.append(option);
  }
  if (next.models.length) menu.value = next.models[0].id;
  showChat();
}

// The preview is bound to the report revision, account and model. Only the
// server can construct a request. Never upload editable text from this tab.
async function chatAction(choice) {
  if (busy || document.hidden || !session || !account) return;
  const current = generation;
  const body = {choice};
  if (choice === 'preview') Object.assign(body,{id:selected,revision:visit.revision,model:byId('model').value});
  if (choice === 'cancel') body.id = selected;
  if (choice === 'send') {
    if (!preview || preview.expires <= Date.now()) return discardPreview();
    Object.assign(body,{id:selected,ticket:preview.ticket});
  }
  discardPreview();
  busy = true;
  byId('feedbackVisit').textContent = '';
  try {
    const result = await request('chat',body);
    if (current !== generation || document.hidden) return;
    if (choice === 'connect') {
      byId('loginLink').href = result.url;
      showAccount({connecting:true,connected:false,models:[]});
    } else if (choice === 'disconnect') showAccount(result);
    else if (choice === 'preview') {
      if (body.model !== byId('model').value) return;
      preview = result;
      byId('chatPrompt').textContent = result.prompt;
      byId('sendNotice').textContent = body.model + ' · Preview valid until ' + time(result.expires)
        + (account.simulated === true ? '. This example stays on this computer.'
          : '. Uses your plan or credits. You cannot recall a sent request.');
      byId('previewBox').hidden = false;
    } else await visitStatus(current);
  } catch {
    if (generation === current) {
      clearCopy('Reopen the report to check the latest permission and request status.');
      byId('feedbackVisit').textContent = 'Could not confirm this action. Check the connection. No automatic retry.';
    }
  } finally { busy = false; }
}

function showPlan(next) {
  plan = next;
  const date = new Date(next.until).toLocaleDateString('en-AU', {dateStyle:'medium'});
  const states = {
    free:'Free · Individual reports', active:'Dashboard · AUD $15/month\nRenews ' + date,
    ending:'Renewal cancelled · Dashboard until ' + date, refunded:'Refunded · Free plan',
    failed:'Payment failed · Free plan', expired:'Subscription ended · Free plan'
  };
  byId('planStatus').textContent = states[next.state];
  byId('subscribe').hidden = next.dashboard;
  byId('cancel').hidden = byId('fail').hidden = next.state !== 'active';
  byId('refund').hidden = !next.dashboard;
  byId('practicePlan').hidden = false;
}

function hideVisit() {
  visit = null;
  showChat();
  byId('visit').hidden = true;
  for (const id of ['comparison','goal','progress','brief','consent','reviewStatus']) byId(id).textContent = '';
}

function showVisit(next) {
  if (visit?.revision === next.revision && visit.dashboard === next.dashboard && visit.ai === next.ai
      && visit.chatAllowed === next.chatAllowed) return;
  visit = next;
  showChat();
  const free = 'Try the dashboard in Practice plan to use this feature.';
  byId('comparison').textContent = next.includesComparison ? 'Both four-week periods are in the approved copy above.' : !next.dashboard ? free : next.comparison ||
    (next.summary ? 'Waiting for permission to compare the earlier summary.' : 'Only a statement was shared.');
  const goal = next.goal;
  const status = {agreed:'Agreed',proposed:'Awaiting response',counter:'Change suggested',declined:'Declined'};
  const needsReply = goal?.status === 'counter';
  let details = next.dashboard ? 'Suggested goal · ' + next.proposal + '\nReview together in seven days.' : free;
  if (goal) {
    const date = new Date(goal.review).toLocaleDateString('en-AU',{dateStyle:'medium'});
    details = status[goal.status] + ' · Version ' + goal.version + '\n' + goal.text + '\nReview ' + date;
    if (goal.status === 'declined' || goal.status === 'agreed') details += '\nNext proposal · ' + next.proposal;
  }
  byId('goal').textContent = details;
  byId('progress').textContent = goal?.progress ? 'One completion shared' : 'Progress private';
  byId('propose').hidden = !next.dashboard || needsReply || goal?.status === 'proposed';
  byId('propose').textContent = goal ? 'Propose again and reset progress sharing' : 'Propose goal';
  byId('agree').hidden = byId('pass').hidden = !needsReply;
  byId('consent').textContent = next.ai
    ? 'Approved until ' + time(next.until) + '. A local text classifier selects a suggested question. Figures come from the report. Each request appears on the phone.'
    : 'Offline preparation is off. The patient can allow it separately on the phone.';
  byId('priorities').hidden = byId('coverage').hidden = !next.ai;
  byId('briefBox').hidden = !next.brief;
  byId('brief').textContent = next.brief?.text ?? '';
  byId('reviewStatus').textContent = next.brief?.reviewed ? 'Reviewed against report' : 'Draft · Check against report';
  byId('review').hidden = !next.brief || next.brief.reviewed;
  byId('visit').hidden = false;
}

async function visitStatus(current) {
  if (!selected) return;
  const result = await request('visit',{id:selected,choice:'status'});
  if (generation === current && !document.hidden) showVisit(result);
}

async function decide(choice, billing) {
  if (busy || document.hidden || !session || (billing ? !plan : !visit)) return;
  const current = generation;
  busy = true;
  byId('feedbackVisit').textContent = '';
  try {
    if (billing) {
      const updated = await request('plan',{choice,version:plan.version});
      if (generation !== current || document.hidden) return;
      showPlan(updated);
      if (current === generation && !document.hidden) await visitStatus(current);
    } else {
      const result = await request('visit',{id:selected,choice,revision:visit.revision});
      if (current === generation && !document.hidden) showVisit(result);
    }
  } catch {
    if (generation === current) {
      clearCopy('Check permission and reopen the report.');
      byId('feedbackVisit').textContent = 'Change unconfirmed. Check the latest plan and visit before trying again.';
    }
  } finally {
    busy = false;
  }
}

if (wireless) {
  for (const choice of ['connect','disconnect','preview','send','cancel'])
    byId(choice+'Chat').onclick = () => chatAction(choice);
  byId('discardChat').onclick = byId('model').onchange = discardPreview;
  byId('reviewChat').onclick = () => decide('reviewChat',false);
  for (const name of ['subscribe','cancel','fail','refund']) byId(name).onclick = () => decide(name,true);
  for (const name of ['propose','agree','pass','priorities','coverage','review']) byId(name).onclick = () => decide(name,false);
}

async function request(action, body = {}) {
  const headers = { 'Content-Type': 'application/json' };
  if (session) headers.Authorization = 'Bearer ' + session;
  const response = await fetch('/' + action, {
    method: 'POST', headers, body: JSON.stringify(body), cache: 'no-store',
    credentials: 'omit', redirect: 'error', signal: AbortSignal.timeout(action === 'pair' ? 8500 : 3500)
  });
  if (!response.ok) throw new Error('Unavailable');
  return response.json();
}

function clearCopy(reason) {
  hideVisit();
  generation++;
  selected = null;
  clearTimeout(expiryTimer);
  byId('report').textContent = '';
  byId('name').textContent = 'No report open';
  byId('expiry').hidden = true;
  byId('contents').hidden = true;
  byId('prompt').textContent = reason;
  byId('prompt').hidden = false;
  for (const button of byId('rows').children) button.setAttribute('aria-pressed', 'false');
}

function disconnected() {
  account = null;
  byId('accountBox').hidden = true;
  byId('accountState').textContent = '';
  byId('loginLink').removeAttribute('href');
  byId('practicePlan').hidden = true;
  clearCopy('No report is available. Check the computer and phone connection.');
  byId('rows').replaceChildren();
  byId('count').textContent = '0';
  byId('empty').hidden = true;
  byId('connection').textContent = 'Connection lost or trial ended. Restart the trial if needed.';
}

const time = value => new Date(value).toLocaleTimeString('en-AU', {timeStyle: 'medium'});

async function openCopy(row, button) {
  if (busy || document.hidden || selected === row.id) return;
  clearCopy('Rechecking Sam’s access…');
  const current = generation;
  busy = true;
  button.disabled = true;
  try {
    const result = await request('open', { id: row.id });
    if (generation !== current || document.hidden) return;
    if (row.expires <= Date.now()) throw new Error('Expired');
    selected = row.id;
    byId('name').textContent = row.name;
    byId('expiry').textContent = 'Until ' + time(row.expires);
    byId('expiry').hidden = false;
    byId('report').textContent = result.report;
    byId('contents').hidden = false;
    byId('prompt').hidden = true;
    button.setAttribute('aria-pressed', 'true');
    expiryTimer = setTimeout(() => clearCopy('Access expired.'), row.expires - Date.now());
    if (wireless) await visitStatus(current);
  } catch {
    clearCopy('Access unavailable. Check the phone before trying again.');
  } finally {
    busy = false;
    button.disabled = false;
  }
}

function showRows(rows) {
  // Keep focus on the original button when the same list is polled again.
  const list = byId('rows');
  if (selected && !rows.some(row => row.id === selected)) {
    clearCopy('Access ended. The shared copy has been closed.');
  }
  byId('count').textContent = String(rows.length);
  byId('empty').hidden = rows.length > 0;
  if (list.children.length === rows.length && rows.every((row, i) => list.children[i].dataset.row === row.id)) return;
  list.replaceChildren();
  for (const row of rows) {
    const button = document.createElement('button');
    button.className = 'visit';
    button.dataset.row = row.id;
    button.setAttribute('aria-pressed', String(selected === row.id));
    const avatar = document.createElement('span');
    avatar.className = 'avatar';
    avatar.textContent = row.name.split(' ').map(word => word[0]).join('');
    const title = document.createElement('span');
    title.textContent = row.name;
    const subtitle = document.createElement('small');
    subtitle.textContent = 'Open report · Until ' + time(row.expires);
    title.append(subtitle);
    button.append(avatar, title);
    button.onclick = () => openCopy(row, button);
    list.append(button);
  }
}

async function refresh() {
  if (busy || document.hidden || !session) return;
  busy = true;
  const current = generation;
  try {
    const result = await request('list');
    if (generation !== current || document.hidden) return;
    const status = wireless ? result.phones + (result.phones === 1 ? ' phone paired' : ' phones paired') : 'Connected to Android';
    byId('connection').textContent = status + ' · Trial ends at ' + time(result.deadline);
    if (wireless) {
      byId('another').hidden = result.phones >= 2;
      byId('another').textContent = !byId('pair').hidden ? 'Cancel pairing' :
        (result.phones ? 'Pair another phone' : 'Pair a phone');
    }
    showRows(result.rows);
    if (wireless) {
      const latest = await request('plan');
      if (generation !== current || document.hidden) return;
      showPlan(latest);
      if (result.chatEnabled) {
        const identity = await request('chat',{choice:'account'});
        if (generation !== current || document.hidden) return;
        showAccount(identity);
      }
      if (generation === current && !document.hidden) await visitStatus(current);
    }
  } catch {
    disconnected();
  } finally {
    busy = false;
  }
}

async function pair() {
  const input = byId('pairCode');
  const code = input.value.replaceAll(' ', '');
  if (!(wireless ? /^\d{11}$/ : /^\d{8}$/).test(code)) {
    byId('feedback').textContent = wireless ? 'Enter all 11 digits, including any leading zero.' : 'Enter all eight digits from the phone.';
    return;
  }
  byId('join').disabled = true;
  if (wireless) byId('end').disabled = true;
  byId('feedback').textContent = 'Checking the phone…';
  try {
    const result = await request('pair', {code});
    session = result.token;
    byId('pair').hidden = true;
    byId('desk').hidden = false;
    await refresh();
    if (!polling) polling = setInterval(refresh, 1250);
  } catch {
    byId('feedback').textContent = wireless
      ? 'Check the code, Wi-Fi and phone screen. Choose a different patient for a second phone. Restart the computer trial after five failed attempts.'
      : 'Check the code and trial window. A used or expired code requires a new trial.';
  } finally {
    input.value = '';
    byId('join').disabled = false;
    if (wireless) byId('end').disabled = false;
  }
}

byId('join').onclick = pair;
if (wireless) byId('another').onclick = () => {
  if (byId('join').disabled) return;
  clearCopy('Report closed while pairing. Select it to check access again.');
  byId('pair').hidden = !byId('pair').hidden;
  byId('pairCode').value = '';
  byId('feedback').textContent = 'Use the new phone code within two minutes.';
  if (!byId('pair').hidden) byId('pairCode').focus();
  refresh();
};
byId('pairCode').onkeydown = event => {
  if (event.key === 'Enter' && !byId('join').disabled) pair();
};
byId('close').onclick = () => clearCopy('Report closed. Select a report to check access again.');
byId('end').onclick = async () => {
  if (!confirm('End the fictional trial for all phones and close all reports?')) return;
  clearInterval(polling);
  if (wireless) byId('another').hidden = true;
  byId('pair').hidden = true;
  disconnected();
  try {
    await request('end');
    byId('connection').textContent = 'Trial ended. Start a new trial to reconnect.';
    session = null;
    byId('end').hidden = true;
  } catch {
    byId('connection').textContent = 'Could not confirm shutdown. Check the trial on the computer.';
  }
};
document.addEventListener('visibilitychange', () => {
  if (document.hidden) clearCopy('Report closed when the tab was hidden. Select it to recheck access.');
  else refresh();
});
window.addEventListener('pagehide', disconnected);
