// Only the person at the local console can issue a one-use owner sign-in key.
import {readFileSync} from 'node:fs';
import {randomBytes} from 'node:crypto';

const template=readFileSync(new URL('squarespace-visit.html',import.meta.url),'utf8');
const token=()=>randomBytes(24).toString('hex');
const reference=row=>'ES-'+row.id.slice(0,12);
const guide=row=>template.replace('{{reference}}',reference(row));
const button=(action,label,id='')=>`<form method="post" action="/owner/${action}">
  <input type="hidden" name="id" value="${id}"><button class="secondary">${label}</button></form>`;

export function ownerDesk({time,page,escape,members,approve,revoke,change,store,manageAccess}) {
  let key, expires, session, until;
  function issueKey() {
    session=undefined;
    expires=time()+5*60000;
    key=token();
    return key;
  }
  function verifiedAction(row,action,title,explanation) {
    return `<details><summary>${title}</summary><p>${explanation}</p>
      <form action="/owner/${action}" method="post"><input type="hidden" name="id" value="${row.id}">
      <label><input type="checkbox" name="verified" value="yes" required> I verified the practitioner, practice and work address again.</label>
      <button>Confirm and continue</button></form></details>`;
  }
  function card(row) {
    const {id,name,practice,email,state}=row;
    const pending=state==='pending';
    return `<section><small>${state.toUpperCase()} · ${reference(row)}</small>
      <h2>${escape(name)}</h2><p>${escape(practice)}<br>${escape(email)}</p>
      ${pending?'':`<a href="/owner/page/${id}">Squarespace guide · ${row.checked?'draft checked':'awaiting check'}</a>`}
      ${state==='active'?button('suspend','Suspend access',id):''}
      ${state==='suspended'?verifiedAction(row,'resume','Restore access','The practitioner must sign in again. Their password stays the same.'):''}
      ${state==='suspended'?verifiedAction(row,'replace','Restore with a new password','The old password stays disabled. Give a verified practitioner a private one-use code. They must activate the page again.'):''}
      ${state==='active'?verifiedAction(row,'reset','Reset password','This ends all local sessions and disables the old password immediately. Give the new code privately to this practitioner.'):''}
      ${!pending && state!=='invited'?'':`<form method="post" action="/owner/approve">
      <input type="hidden" name="id" value="${id}">
      <label><input type="checkbox" name="verified" value="yes" required> I checked identity, practice and work email in this rehearsal.</label>
      <button>${pending?'Approve and create page':'Replace approval code'}</button></form>`}
      <details><summary>${pending?'Decline request':'Revoke access'}</summary>
      <p>This removes the account and ends access here. Remove any separate Squarespace draft manually.</p>
      ${button('remove','Confirm removal',id)}</details></section>`;
  }
  function overview() {
    const rows=[...members.values()];
    const counts=['pending','invited','active','suspended'].map(state=>rows.filter(row=>row.state===state).length+' '+state);
    const log=(store?.recent()??[]).map(event=>`<li>${new Date(event.at).toLocaleString('en-AU')} · ES-${escape(event.reference)} · ${escape(event.action)}</li>`).join('');
    return page('Practitioner access',`<p>${counts.join(' &nbsp; · &nbsp; ')}</p>
      <a href="/owner">Refresh requests</a> · <a href="/request" target="_blank" rel="noopener">Try a fictional request</a>
      ${button('logout','Sign out of owner desk')}
      <aside>Approval creates a local dashboard and a separate Squarespace guide. Nothing is uploaded. Keep all Squarespace drafts disabled.</aside>
      <div class="grid">${rows.sort((a,b)=>Number(b.state==='pending')-Number(a.state==='pending')).map(card).join('')||'<p>No requests yet. Try Casey Trial, Wattle Sample and casey@example.org.</p>'}</div>
      <details><summary>Recent activity on this computer</summary><ol>${log}</ol></details>`);
  }
  function kit(row) {
    return page('Squarespace draft',`<a href="/owner">Back to owner desk</a>
      <p>For ${escape(row.name)} · ${escape(row.practice)}. Only the anonymous reference appears in the guide.</p>
      <section><small>MANUAL SETUP</small><h2>Visit guide ${reference(row)}</h2>
      <p>Suggested slug <code>/visit-${row.id.slice(0,12)}</code></p>
      <ol><li>Duplicate a blank, disabled page under Not Linked. Keep the copy disabled and the website private.</li>
      <li>Set the title and slug above. Paste the HTML into an HTML code block, or copy the rendered text below into native text blocks.</li>
      <li>Preview on desktop and mobile. Check the reference and confirm signed-out visitors cannot view the draft.</li></ol>
      <details><summary>Copy HTML</summary><textarea readonly aria-label="Squarespace HTML" rows="12">${escape(guide(row))}</textarea></details>
      <a href="/owner/download/${row.id}">Save HTML as a text file</a>
      ${button('check',row.checked?'Mark for recheck':'I checked the disabled draft',row.id)}
      </section><aside>A page slug or shared password cannot verify an individual. Keep login details and patient information off Squarespace.</aside>
      ${guide(row)}`);
  }
  function handle({path,req,send,redirect,values}) {
    const cookie=/(?:^|; *)enowner=([a-f0-9]{48})(?:;|$)/.exec(req.headers.cookie||'')?.[1];
    const authenticated=session && session===cookie && time()<until;
    const setCookie=(value,seconds)=>({'Set-Cookie':`enowner=${value}; Path=/owner; HttpOnly; SameSite=Strict; Max-Age=${seconds}`,Location:'/owner'});
    if (req.method==='GET' && path==='/owner') {
      if (authenticated) return send(200,overview());
      return send(200,page('Owner sign-in',`<p>Type <b>owner</b> in the private console for a single-use key. It expires in five minutes.</p>
        <form action="/owner/login" method="post"><label>Owner key<input type="password" name="key" autocomplete="off" required></label><button>Open owner desk</button></form>`));
    }
    if (values && path==='/owner/login') {
      if (!key || time()>=expires || values.size!==1 || values.get('key')!==key)
        return send(403,page('Check your key','<a href="/owner">Try again</a>'));
      key=undefined;
      session=token();
      until=time()+900000;
      return send(303,'',setCookie(session,900));
    }
    if (!authenticated) return send(403,page('Owner sign-in required','<a href="/owner">Sign in again</a>'));
    if (!values) {
      const match=/^\/owner\/(page|download)\/([a-f0-9]{24})$/.exec(path);
      const row=members.get(match?.[2]);
      if (!row?.dashboard) return send(404);
      if (match[1]==='page') return send(200,kit(row));
      return send(200,guide(row),{'Content-Type':'text/plain;charset=utf-8','Content-Disposition':'attachment; filename="'+reference(row)+'.txt"'});
    }
    if (path==='/owner/logout') {
      session=undefined;
      return send(303,'',setCookie('',0));
    }
    const id=values.get('id');
    const row=members.get(id);
    if (!row) return send(404);
    if (path==='/owner/suspend' && values.size===1) {
      return manageAccess(id,'suspend') ? redirect('/owner') : send(409);
    }
    if (path==='/owner/resume' && values.size===2 && values.get('verified')==='yes') {
      return manageAccess(id,'resume') ? redirect('/owner') : send(409);
    }
    const replace=path==='/owner/replace';
    const reset=path==='/owner/reset' || replace;
    if ((path==='/owner/approve'||reset) && values.size===2 && values.get('verified')==='yes') {
      const code=reset ? manageAccess(id,replace?'replace':'reset') : approve(id);
      if (!code) return send(409);
      return send(200,page(reset?'Set a new password':'Dashboard created',`<p>${escape(row.name)} · ${escape(row.email)}</p>
        <aside>Single-use activation code · 15 minutes<p><code>${code}</code></p></aside>
        <p>Use this code in a separate test browser. Keep it off Squarespace. Refreshing this submission can replace the code.</p>
        <a href="/owner/page/${id}">Prepare Squarespace draft</a> · <a href="/owner">Back to owner desk</a>`));
    }
    if (values.size!==1) return send(400);
    if (path==='/owner/check' && row.dashboard) {
      change({...row,checked:!row.checked},row.checked?'Draft check cleared':'Draft checked manually');
      return redirect('/owner');
    }
    if (path==='/owner/remove') {
      revoke(id);
      return redirect('/owner');
    }
    return send(400);
  }
  return {issueKey,handle};
}
